// SPDX-License-Identifier: AGPL-3.0-only
package io.github.gblandro.p5m

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Logitech G29 pelo USB Host. A leitura mora numa thread propria. Tirar o
 * cabo fecha a conexao e devolve o DualSense; nao derruba o processo.
 *
 * A chave em cima do volante fica em PS3. PS4 anuncia outro produto e nao
 * aceita a mola. O modo Driving Force (c294) recebe o comando que o faz
 * reaparecer como G29 nativo.
 */
class VolanteG29(private val context: Context)
{
	enum class Ligacao { FORA, PERMISSAO, PS4, NATIVO }

	@Volatile var ligacao = Ligacao.FORA
		private set
	@Volatile var leitura: MapeamentoDeVolante.Leitura? = null
		private set
	@Volatile var faixaAplicada = false
		private set
	@Volatile var graus = 0f
		private set
	@Volatile var gas = 0
		private set
	@Volatile var freio = 0
		private set

	private val usb = context.getSystemService(Context.USB_SERVICE) as UsbManager
	private val principal = Handler(Looper.getMainLooper())
	private val ouvintes = CopyOnWriteArrayList<() -> Unit>()
	private val vivo = AtomicBoolean(false)
	private var conexao: UsbDeviceConnection? = null
	private var entrada: UsbEndpoint? = null
	private var saida: UsbEndpoint? = null
	private var ifaceNumero = 0
	private var leitor: Thread? = null
	private var alcance = MapeamentoDeVolante.ALCANCE_PADRAO
	private var ultimoAviso = 0L
	private val io = Any()

	fun texto(): String
	{
		val l = leitura
		return when(ligacao)
		{
			Ligacao.FORA -> "Not connected"
			Ligacao.PERMISSAO -> "Waiting for USB permission"
			Ligacao.PS4 -> "Switch on top to PS3"
			Ligacao.NATIVO ->
				if(l == null) "Connected"
				else "%.0f°  gas %d%%  brake %d%%".format(graus, gas * 100 / 255, freio * 100 / 255)
		}
	}

	fun observar(ouvinte: () -> Unit): () -> Unit
	{
		ouvintes.add(ouvinte)
		return { ouvintes.remove(ouvinte) }
	}

	fun ligar()
	{
		if(!vivo.compareAndSet(false, true))
			return
		val filtro = IntentFilter().apply {
			addAction(ACAO_PERMISSAO)
			addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
			addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
		}
		if(Build.VERSION.SDK_INT >= 33)
			context.registerReceiver(receptor, filtro, Context.RECEIVER_NOT_EXPORTED)
		else
			context.registerReceiver(receptor, filtro)
		procurar()
	}

	fun definirAlcance(graus: Int)
	{
		alcance = graus.coerceIn(MapeamentoDeVolante.ALCANCE_MIN, MapeamentoDeVolante.ALCANCE_MAX)
		if(ligacao == Ligacao.NATIVO)
			enviarFaixaEMola()
	}

	private val receptor = object: BroadcastReceiver()
	{
		override fun onReceive(c: Context?, intent: Intent?)
		{
			val acao = intent?.action ?: return
			val dispositivo = dispositivoDe(intent) ?: run {
				if(acao == UsbManager.ACTION_USB_DEVICE_DETACHED)
					fechar()
				return
			}
			if(!MapeamentoDeVolante.conhecido(dispositivo.vendorId, dispositivo.productId))
				return
			when(acao)
			{
				UsbManager.ACTION_USB_DEVICE_DETACHED -> fechar()
				UsbManager.ACTION_USB_DEVICE_ATTACHED -> pedirOuAbrir(dispositivo)
				ACAO_PERMISSAO ->
					if(intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false))
						abrir(dispositivo)
					else
					{
						ligacao = Ligacao.FORA
						avisar()
					}
			}
		}
	}

	private fun procurar()
	{
		try
		{
			usb.deviceList.values.firstOrNull {
				MapeamentoDeVolante.conhecido(it.vendorId, it.productId)
			}?.let { pedirOuAbrir(it) }
		}
		catch(e: Exception)
		{
			Trace.log(context, "G29 scan failed: ${e.message}")
		}
	}

	private fun pedirOuAbrir(dispositivo: UsbDevice)
	{
		try
		{
			if(usb.hasPermission(dispositivo))
				abrir(dispositivo)
			else
			{
				ligacao = Ligacao.PERMISSAO
				avisar()
				usb.requestPermission(dispositivo, pedido())
			}
		}
		catch(e: Exception)
		{
			Trace.log(context, "G29 permission failed: ${e.message}")
			ligacao = Ligacao.FORA
			avisar()
		}
	}

	private fun pedido(): PendingIntent
	{
		val flags = PendingIntent.FLAG_UPDATE_CURRENT or
			if(Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
		val intento = Intent(ACAO_PERMISSAO).setPackage(context.packageName)
		return PendingIntent.getBroadcast(context, 0, intento, flags)
	}

	private fun abrir(dispositivo: UsbDevice)
	{
		fecharLeitor()
		val conn = try { usb.openDevice(dispositivo) } catch(e: Exception) { null }
		if(conn == null)
		{
			ligacao = Ligacao.FORA
			avisar()
			return
		}
		var entradaAchada: UsbEndpoint? = null
		var saidaAchada: UsbEndpoint? = null
		var numero = 0
		var reivindicou = false
		for(i in 0 until dispositivo.interfaceCount)
		{
			val iface = dispositivo.getInterface(i)
			if(!conn.claimInterface(iface, true))
				continue
			reivindicou = true
			numero = iface.id
			for(e in 0 until iface.endpointCount)
			{
				val ep = iface.getEndpoint(e)
				if(ep.direction == UsbConstants.USB_DIR_IN && entradaAchada == null)
					entradaAchada = ep
				if(ep.direction == UsbConstants.USB_DIR_OUT && saidaAchada == null)
					saidaAchada = ep
			}
			if(entradaAchada != null)
				break
			conn.releaseInterface(iface)
			reivindicou = false
		}
		if(!reivindicou || entradaAchada == null)
		{
			conn.close()
			ligacao = Ligacao.FORA
			avisar()
			Trace.log(context, "G29 has no interrupt in endpoint")
			return
		}
		conexao = conn
		entrada = entradaAchada
		saida = saidaAchada
		ifaceNumero = numero
		if(dispositivo.productId == MapeamentoDeVolante.PID_PS4)
		{
			ligacao = Ligacao.PS4
			leitura = null
			avisar()
			Trace.log(context, "G29 is in PS4 mode. Flip the switch on top of the wheel to PS3.")
			return
		}
		if(dispositivo.productId == MapeamentoDeVolante.PID_COMPAT)
		{
			val bcd = bcdDevice(conn)
			if(MapeamentoDeVolante.g29EmCompat(bcd))
			{
				Trace.log(context, "G29 in compatibility mode (bcd 0x${bcd.toString(16)}): switching to native")
				MapeamentoDeVolante.comandosModoNativo().forEach { enviar(it) }
			}
			else
				Trace.log(context, "Logitech wheel 0xc294 is not a G29 (bcd 0x${bcd.toString(16)})")
			// O aparelho se desconecta e volta como c24f. Fechar aqui evita
			// ler um pacote do modo antigo no meio da troca.
			fechar()
			return
		}
		ligacao = Ligacao.NATIVO
		faixaAplicada = false
		enviarFaixaEMola()
		avisar()
		Trace.log(context, "G29 connected, native mode, range ${alcance}°")
		val t = Thread({ ler(conn, entradaAchada) }, "p5m-g29")
		t.isDaemon = true
		leitor = t
		t.start()
	}

	private fun ler(conn: UsbDeviceConnection, ep: UsbEndpoint)
	{
		val buf = ByteArray(maxOf(ep.maxPacketSize, 64))
		while(vivo.get() && conexao === conn)
		{
			val n = try { synchronized(io) { conn.bulkTransfer(ep, buf, buf.size, 80) } } catch(e: Exception) { -1 }
			if(n <= 0)
				continue
			val lido = try { MapeamentoDeVolante.interpretar(buf.copyOf(n)) } catch(e: Exception) { null }
				?: continue
			leitura = lido
			val meia = if(faixaAplicada) alcance / 2f else MapeamentoDeVolante.CURSO_EIXO / 2f
			graus = lido.volante * meia
			gas = lido.acelerador
			freio = lido.freio
			val agora = android.os.SystemClock.uptimeMillis()
			if(agora - ultimoAviso >= 16L)
			{
				ultimoAviso = agora
				avisar()
			}
		}
	}

	private fun enviarFaixaEMola()
	{
		val faixa = MapeamentoDeVolante.comandoFaixa(alcance)
		val ok = enviar(faixa)
		faixaAplicada = ok
		MapeamentoDeVolante.comandosMola(MapeamentoDeVolante.MOLA).forEach { enviar(it) }
	}

	private fun enviar(cmd: ByteArray): Boolean
	{
		val conn = conexao ?: return false
		return try
		{
			synchronized(io)
			{
				val controle = conn.controlTransfer(0x21, 0x09, 0x0200, ifaceNumero, cmd, cmd.size, 200)
				val ep = saida
				val interrupcao = if(ep != null) conn.bulkTransfer(ep, cmd, cmd.size, 200) else -1
				controle >= 0 || interrupcao >= 0
			}
		}
		catch(e: Exception)
		{
			false
		}
	}

	private fun bcdDevice(conn: UsbDeviceConnection): Int
	{
		val buf = ByteArray(18)
		val n = try { conn.controlTransfer(0x80, 0x06, 0x0100, 0, buf, buf.size, 200) } catch(e: Exception) { -1 }
		if(n < 14)
			return 0
		return (buf[12].toInt() and 0xff) or ((buf[13].toInt() and 0xff) shl 8)
	}

	private fun fecharLeitor()
	{
		val antiga = conexao
		conexao = null
		entrada = null
		saida = null
		leitura = null
		graus = 0f
		gas = 0
		freio = 0
		faixaAplicada = false
		try { antiga?.close() } catch(_: Exception) {}
		leitor = null
	}

	private fun fechar()
	{
		fecharLeitor()
		ligacao = Ligacao.FORA
		avisar()
	}

	private fun avisar()
	{
		if(ouvintes.isEmpty())
			return
		principal.post {
			for(o in ouvintes)
			{
				try { o() } catch(_: Exception) {}
			}
		}
	}

	private fun dispositivoDe(intent: Intent): UsbDevice? =
		if(Build.VERSION.SDK_INT >= 33)
			intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
		else
			@Suppress("DEPRECATION")
			intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)

	companion object
	{
		private const val ACAO_PERMISSAO = "io.github.gblandro.p5m.USB_G29"
	}
}
