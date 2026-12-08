// SPDX-License-Identifier: AGPL-3.0-only
package io.github.gblandro.p5m

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.input.InputManager
import android.os.Handler
import android.os.Looper
import android.os.Build
import android.view.InputDevice
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.metallic.chiaki.session.StreamInput
import kotlin.math.sqrt

/**
 * O giroscopio e o acelerometro do DualSense, a caminho do console.
 *
 * O chiaki Android le os sensores padrao do aparelho, o que num celular e o
 * certo: o celular e o controle. No Quest o aparelho e o headset, entao a mira
 * de um jogo com giroscopio seguia a cabeca do jogador -- ou nada, se o
 * sistema nao expusesse o sensor. O DualSense se declara com SOURCE_SENSOR, e
 * desde a API 31 o Android entrega os sensores dele por
 * `InputDevice.getSensorManager()`, ja em unidades do SI.
 *
 * Os eixos sao os mesmos que o SDL entrega ao chiaki-ng no PC: os dois vem do
 * relatorio cru do controle, sem troca de eixo nem de sinal (o driver do kernel
 * repassa x, y e z na ordem do relatorio, e o Android so converte a unidade).
 * A orientacao sai do mesmo Madgwick do chiaki (lib/src/orientation.c),
 * portado aqui, com o mesmo zero de aceleracao que o console pode pedir.
 */
/**
 * [diarioProprio]: escreve sozinho a linha de dez segundos no diario. A tela
 * imersiva ja faz isso no resumo de saude dela e passa false; o modo janela nao
 * tem resumo nenhum, e sem esta linha nao dava para saber se o controle fica
 * lento durante a janela -- a suspeita da dev.206 e da dev.209, em que o enlace
 * lento aparecia logo na sessao seguinte a uma janela.
 */
class MovimentoDualSense(private val context: Context, private val input: StreamInput,
		private val diarioProprio: Boolean = true)
	: DefaultLifecycleObserver, SensorEventListener
{
	private var gerente: SensorManager? = null
	private var dispositivo: String? = null
	private var ligado = false
	// Os sensores chegam numa thread so deles. Juntos passam de 400 eventos
	// por segundo, e na principal cada um disputava lugar com os botoes e o
	// ciclo de vida: qualquer engasgo da interface atrasava a mira.
	private var threadSensores: android.os.HandlerThread? = null

	/**
	 * Movimento para o console, escolhido no lancador (Motion controls),
	 * desligado de fabrica. Desligado, os sensores continuam sendo lidos, mas
	 * so contados: a contagem e o termometro do enlace Bluetooth (ver
	 * [giroNaUltimaJanela]) e o aviso de enlace lento depende dela. O filtro de
	 * orientacao e o envio ao console, que sao o custo, ficam de fora.
	 */
	private val enviar = StreamQualityPrefs(context).motionControls

	/**
	 * A rolagem do controle vira o eixo horizontal do analogico esquerdo.
	 * Independente de [enviar]: o giroscopio que o jogo le continua sendo o
	 * outro interruptor. Quem escreve e a principal; quem le e esta thread.
	 */
	@Volatile var inclinacaoAtiva = false
	@Volatile var suavizacaoMs = 40f
	/** Guinada em volta da gravidade, em vez da rolagem. Quem escreve e a principal. */
	@Volatile var rotacaoAtiva = false
	/** Teto da integral, em radianos. Zero nao corta. */
	@Volatile var tetoGuinadaRad = 0f
	@Volatile var rolagemPublicada = 0f
	@Volatile var rolagemValida = false
	@Volatile var diagGraus = 0f
		private set
	@Volatile var diagCima = -1
		private set
	@Volatile var diagLateral = -1
		private set

	/** Linha curta para o painel e o diario. Nao aloca no caminho de cada eixo. */
	fun diagTexto(): String
	{
		if(!inclinacaoAtiva)
			return "off"
		if(!ligado)
			return "no sensor"
		if(!rolagemValida)
			return "waiting"
		if(rotacaoAtiva)
			return "%.0f° yaw".format(diagGraus)
		val nome = "XYZ"
		val c = diagCima
		val l = diagLateral
		val eixos = if(c in 0..2 && l in 0..2) "up ${nome[c]} roll ${nome[l]}" else "roll"
		return "%.0f° %s".format(diagGraus, eixos)
	}

	// A ultima leitura pronta para o console, e se o envio ja esta na fila da
	// principal. O StreamInput do chiaki so e tocado pela principal (botoes,
	// analogicos); o movimento entra por ela tambem, sem virar a segunda
	// thread a mexer no estado do controle. Um Runnable so, reaproveitado:
	// leituras que chegam enquanto ele espera so atualizam os numeros.
	private val saida = FloatArray(10)
	private var envioNaFila = false
	private val enviarAgora = Runnable {
		val v = FloatArray(10)
		synchronized(trava)
		{
			saida.copyInto(v)
			envioNaFila = false
		}
		input.p5mMovimento(v[0], v[1], v[2], v[3], v[4], v[5], v[6], v[7], v[8], v[9])
	}

	// Tudo abaixo so e tocado na thread dos sensores, menos o zerar(), que
	// entra pela trava.
	private val trava = Any()
	private var gx = 0f; private var gy = 0f; private var gz = 0f
	private var ax = 0f; private var ay = 1f; private var az = 0f
	private var realX = 0f; private var realY = 1f; private var realZ = 0f
	// Reusados na thread dos sensores: uma amostra por evento, sem alocar.
	private val gravidade = FloatArray(3)
	private val gravidade0 = FloatArray(3)
	private var zeroX = 0f; private var zeroY = 0f; private var zeroZ = 0f
	private val orientacao = Madgwick()
	private var ultimoEnvioNs = 0L
	// A pose em que o jogador disse "reto". A primeira amostra com a direcao
	// ligada escolhe o eixo de cima (Z no DualSense deitado, Y se o sensor
	// vier o contrario) e zera a rolagem nessa pose.
	private var escolherCima = true
	private var cima = 2
	private var lateral = 0
	private var g0x = 0f
	private var g0y = 0f
	private var g0z = 1f
	private var neutro = 0f
	private var suave = 0f
	private var ultimoRollUs = 0L
	private var amostrasReto = 0
	private var somaReto = 0f
	private val guinada = MapeamentoDeMovimento.GuinadaEstado()
	private var ultimoGyroUs = 0L
	private var gravidadePronta = false

	// Para o diario.
	@Volatile private var amostrasGiro = 0
	@Volatile private var amostrasAcel = 0
	@Volatile private var primeiraAnotada = false

	/**
	 * Controle religado no meio da sessao volta como outro InputDevice, e os
	 * sensores do antigo morrem calados: a dev.206 ficou com 0 amostras ate o
	 * fim da sessao depois de o dono desligar e ligar o DualSense. O aviso de
	 * dispositivo do chiaki nao chegava aqui; o do proprio Android chega.
	 */
	private val principal = Handler(Looper.getMainLooper())
	private val aoMudarDispositivo = object: InputManager.InputDeviceListener
	{
		override fun onInputDeviceAdded(deviceId: Int) = agendarReligar()
		override fun onInputDeviceChanged(deviceId: Int) {}
		override fun onInputDeviceRemoved(deviceId: Int) = agendarReligar()
	}
	private val religarAgora = Runnable { religar() }

	private val diario = object: Runnable
	{
		override fun run()
		{
			Trace.log(context, janela())
			val g = giroNaUltimaJanela
			// Mesma regua do aviso da tela imersiva (VrStreamActivity).
			if(g in 200 until 1300)
				Trace.log(context, "Controller link: reduced input rate ($g motion samples in 10 s, " +
						"about 2000 when healthy)")
			principal.postDelayed(this, 10_000L)
		}
	}

	private fun agendarReligar()
	{
		// Meio segundo: o controle recem-chegado ainda esta montando os
		// dispositivos irmaos (touchpad, sensores) quando o primeiro aviso sai.
		principal.removeCallbacks(religarAgora)
		principal.postDelayed(religarAgora, 500)
	}

	override fun onResume(owner: LifecycleOwner)
	{
		(context.getSystemService(Context.INPUT_SERVICE) as InputManager)
			.registerInputDeviceListener(aoMudarDispositivo, principal)
		ligar()
		if(diarioProprio)
		{
			amostrasGiro = 0
			amostrasAcel = 0
			principal.removeCallbacks(diario)
			principal.postDelayed(diario, 10_000L)
		}
	}

	override fun onPause(owner: LifecycleOwner)
	{
		(context.getSystemService(Context.INPUT_SERVICE) as InputManager)
			.unregisterInputDeviceListener(aoMudarDispositivo)
		principal.removeCallbacks(religarAgora)
		principal.removeCallbacks(diario)
		desligar()
	}

	/** Procura o controle de novo: ele pode ter chegado depois da sessao. */
	fun religar()
	{
		desligar()
		ligar()
	}

	fun ligar()
	{
		if(ligado)
			return
		if(Build.VERSION.SDK_INT < Build.VERSION_CODES.S)
		{
			Trace.log(context, "Controller motion: needs Android 12 for the controller's own sensors")
			return
		}
		val controle = acharControle()
		if(controle == null)
		{
			Trace.log(context, "Controller motion: no gamepad with motion sensors connected")
			return
		}
		val sm = controle.sensorManager
		val acel = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
		val giro = sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
		if(acel == null && giro == null)
		{
			Trace.log(context, "Controller motion: '${controle.name}' has no accelerometer or gyroscope")
			return
		}
		if(acel == null)
			Trace.log(context, "Controller motion: '${controle.name}' has no accelerometer; tilt steering has nothing to read")
		if(giro == null)
			Trace.log(context, "Controller motion: '${controle.name}' has no gyroscope; motion passthrough stays off")
		val t = android.os.HandlerThread("p5m-movimento").also { it.start() }
		threadSensores = t
		val h = Handler(t.looper)
		if(acel != null)
			sm.registerListener(this, acel, PERIODO_US, h)
		if(giro != null)
			sm.registerListener(this, giro, PERIODO_US, h)
		gerente = sm
		dispositivo = controle.name
		ligado = true
		Trace.log(context, "Controller motion: reading '${controle.name}' " +
				"(accel ${if(acel == null) "missing" else "'${acel.name}' range ${acel.maximumRange}"}, " +
				"gyro ${if(giro == null) "missing" else "'${giro.name}' range ${giro.maximumRange}"})" +
				when
				{
					enviar && inclinacaoAtiva -> ""
					inclinacaoAtiva -> "; tilt steering, motion passthrough is off"
					enviar -> ""
					else -> "; counted only, motion controls are off"
				})
	}

	fun desligar()
	{
		if(!ligado)
			return
		gerente?.unregisterListener(this)
		gerente = null
		threadSensores?.quitSafely()
		threadSensores = null
		principal.removeCallbacks(enviarAgora)
		synchronized(trava) { envioNaFila = false }
		ligado = false
	}

	/**
	 * O console pediu para zerar: a posicao atual do controle vira a de
	 * repouso. O mesmo que o chiaki-ng faz com o evento MOTION_RESET.
	 */
	fun zerar()
	{
		synchronized(trava)
		{
			zeroX = realX
			zeroY = realY - 1f
			zeroZ = realZ
			orientacao.reiniciar()
			escolherCima = true
			amostrasReto = 0
			somaReto = 0f
			guinada.reiniciar()
			ultimoGyroUs = 0L
			suave = 0f
			rolagemValida = false
			rolagemPublicada = 0f
			diagGraus = 0f
		}
		Trace.log(context, "Controller motion: the console asked for a motion reset")
	}

	/** A pose de agora passa a ser reto. A proxima amostra e que mede. */
	fun recentrarInclinacao()
	{
		synchronized(trava)
		{
			escolherCima = true
			amostrasReto = 0
			somaReto = 0f
			guinada.reiniciar()
			ultimoGyroUs = 0L
			suave = 0f
			rolagemValida = false
			rolagemPublicada = 0f
			diagGraus = 0f
		}
	}

	fun definirInclinacao(ativa: Boolean, tauMs: Float, rotacao: Boolean = false, tetoRad: Float = 0f)
	{
		suavizacaoMs = tauMs
		tetoGuinadaRad = tetoRad
		val mudouEixo = rotacao != rotacaoAtiva
		if(mudouEixo)
		{
			synchronized(trava)
			{
				guinada.reiniciar()
				ultimoGyroUs = 0L
				suave = 0f
				escolherCima = true
				amostrasReto = 0
				somaReto = 0f
				rolagemValida = false
				rolagemPublicada = 0f
				diagGraus = 0f
			}
		}
		rotacaoAtiva = rotacao
		val ligarAgora = ativa && !inclinacaoAtiva
		inclinacaoAtiva = ativa
		// O giroscopio para o console pode estar desligado. A rolagem precisa
		// dos sensores mesmo assim, e o controle pode ter chegado depois.
		if(ligarAgora && !ligado)
			ligar()
	}

	/**
	 * Amostras de giroscopio na ultima janela de dez segundos, ou -1.
	 *
	 * E tambem o termometro do enlace Bluetooth: o controle manda um relatorio
	 * por intervalo de conexao. A dev.204 (enlace em sniff, ~11 ms) teve ~850;
	 * a dev.205, com o controle religado, ~2000. Em sniff a haptica atrasa.
	 */
	@Volatile var giroNaUltimaJanela = -1
		private set

	/** A linha do diario, a cada dez segundos. */
	fun janela(): String
	{
		if(!ligado)
			return "Controller motion 10s: off"
		val g = amostrasGiro; amostrasGiro = 0
		giroNaUltimaJanela = g
		val a = amostrasAcel; amostrasAcel = 0
		val (ox, oy, oz, ow) = synchronized(trava) { orientacao.paraOConsole() }
		val tilt = if(inclinacaoAtiva) ", tilt ${diagTexto()}, accel %.2f %.2f %.2f".format(realX, realY, realZ) else ""
		return "Controller motion 10s: $g gyro and $a accel samples from '$dispositivo', " +
				"gyro %.2f %.2f %.2f rad/s, accel %.2f %.2f %.2f g, orient %.2f %.2f %.2f %.2f"
					.format(gx, gy, gz, ax, ay, az, ox, oy, oz, ow) + tilt
	}

	override fun onSensorChanged(event: SensorEvent)
	{
		val v = event.values
		val querFiltro = enviar
		val querRolagem = inclinacaoAtiva
		if(!querFiltro && !querRolagem)
		{
			when(event.sensor.type)
			{
				Sensor.TYPE_ACCELEROMETER -> amostrasAcel++
				Sensor.TYPE_GYROSCOPE -> amostrasGiro++
			}
			return
		}
		val microssegundos = event.timestamp / 1000L
		var notaEixo: String? = null
		val conhecido = synchronized(trava)
		{
			when(event.sensor.type)
			{
				Sensor.TYPE_ACCELEROMETER ->
				{
					amostrasAcel++
					val gOk = MapeamentoDeMovimento.emGravidade(v[0], v[1], v[2], gravidade)
					if(gOk)
					{
						realX = gravidade[0]
						realY = gravidade[1]
						realZ = gravidade[2]
						gravidadePronta = true
					}
					if(querRolagem && gOk && !rotacaoAtiva)
						notaEixo = atualizarRolagem(gravidade, microssegundos)
					if(querFiltro)
					{
						if(!gOk)
						{
							realX = v[0] / SensorManager.GRAVITY_EARTH
							realY = v[1] / SensorManager.GRAVITY_EARTH
							realZ = v[2] / SensorManager.GRAVITY_EARTH
						}
						ax = realX - zeroX
						ay = realY - zeroY
						az = realZ - zeroZ
						orientacao.atualizar(gx, gy, gz, ax, ay, az, microssegundos)
					}
					true
				}
				Sensor.TYPE_GYROSCOPE ->
				{
					amostrasGiro++
					gx = v[0]
					gy = v[1]
					gz = v[2]
					if(querRolagem && rotacaoAtiva)
						notaEixo = integrarGuinada(microssegundos)
					if(querFiltro)
						orientacao.atualizar(gx, gy, gz, ax, ay, az, microssegundos)
					true
				}
				else -> false
			}
		}
		if(!conhecido)
			return
		val nota = notaEixo
		if(nota != null)
			Trace.log(context, nota)
		if(!primeiraAnotada)
		{
			primeiraAnotada = true
			Trace.log(context, "Controller motion: first sample, ${event.sensor.name} " +
					v.joinToString(" ") { "%.3f".format(it) })
		}
		// A rolagem ja foi publicada nos volatiles. O envio ao console so
		// existe quando o jogo e que le o giroscopio; sem isso, este retorno
		// e o que separa as duas funcoes.
		if(!querFiltro)
			return
		// Os dois sensores juntos passam de 400 amostras por segundo, e cada
		// envio atravessa o JNI. O chiaki manda o estado ao console no maximo a
		// cada 8 ms; mais que isso aqui so gastaria CPU.
		val agora = System.nanoTime()
		if(agora - ultimoEnvioNs < INTERVALO_ENVIO_NS)
			return
		ultimoEnvioNs = agora
		val postar = synchronized(trava)
		{
			val (ox, oy, oz, ow) = orientacao.paraOConsole()
			saida[0] = gx; saida[1] = gy; saida[2] = gz
			saida[3] = ax; saida[4] = ay; saida[5] = az
			saida[6] = ox; saida[7] = oy; saida[8] = oz; saida[9] = ow
			!envioNaFila.also { envioNaFila = true }
		}
		if(postar)
			principal.post(enviarAgora)
	}

	override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) {}

	/**
	 * Chamado com [trava] segurada, na amostra do giroscopio, com a rotacao ligada.
	 * A gravidade mais recente diz qual eixo e o de cima.
	 */
	private fun integrarGuinada(us: Long): String?
	{
		if(!gravidadePronta)
			return null
		val dt = if(ultimoGyroUs == 0L) 0f
			else ((us - ultimoGyroUs).coerceIn(0L, 50_000L)) / 1_000_000f
		ultimoGyroUs = us
		val modulo = sqrt(gx * gx + gy * gy + gz * gz)
		val taxa = MapeamentoDeMovimento.taxaGuinada(gx, gy, gz, realX, realY, realZ)
		val ang = guinada.atualizar(taxa, modulo, dt, tetoGuinadaRad)
		val publicado = if(suavizacaoMs <= 0f || dt <= 0f) ang
			else MapeamentoDeMovimento.suavizar(suave, ang,
					MapeamentoDeMovimento.alfa(dt, suavizacaoMs)).also { suave = it }
		val primeira = !rolagemValida
		publicarRolagem(publicado)
		return if(primeira)
			"Steering: rotation, yaw around gravity, this pose is straight ahead"
		else null
	}

	/**
	 * Chamado com [trava] segurada, so na amostra do acelerometro.
	 * Devolve uma linha de diario quando acaba de escolher o reto, ou null.
	 */
	private fun atualizarRolagem(g: FloatArray, us: Long): String?
	{
		if(escolherCima)
		{
			val (c, l) = MapeamentoDeMovimento.eixosDaGravidade(g)
			cima = c
			lateral = l
			somaReto += MapeamentoDeMovimento.anguloNoPlano(g, c, l)
			amostrasReto++
			if(amostrasReto < 6)
				return null
			neutro = somaReto / amostrasReto
			g0x = g[0]
			g0y = g[1]
			g0z = g[2]
			suave = 0f
			ultimoRollUs = us
			escolherCima = false
			amostrasReto = 0
			somaReto = 0f
			publicarRolagem(0f)
			val nome = "XYZ"
			return "Tilt steering: straight ahead, up ${nome[c]} roll ${nome[l]}, " +
					"accel %.2f %.2f %.2f g".format(g[0], g[1], g[2])
		}
		gravidade0[0] = g0x
		gravidade0[1] = g0y
		gravidade0[2] = g0z
		val melhor = MapeamentoDeMovimento.lateralMelhor(g, gravidade0, cima, lateral)
		if(melhor != lateral)
		{
			// O repouso continua sendo a pose gravada. O angulo reto passa a
			// ser o dessa pose no eixo que de fato se mexeu, entao a inclinacao
			// que revelou o eixo ja vira o volante, em vez de virar o novo reto.
			lateral = melhor
			neutro = MapeamentoDeMovimento.anguloNoPlano(gravidade0, cima, melhor)
			suave = 0f
			ultimoRollUs = us
			val nome = "XYZ"
			val nota = "Tilt steering: roll axis corrected to ${nome[melhor]}, up ${nome[cima]}"
			val alvo = MapeamentoDeMovimento.anguloNoPlano(g, cima, lateral) - neutro
			publicarRolagem(alvo)
			suave = alvo
			return nota
		}
		val alvo = MapeamentoDeMovimento.anguloNoPlano(g, cima, lateral) - neutro
		val dt = ((us - ultimoRollUs).coerceIn(0L, 50_000L)) / 1_000_000f
		ultimoRollUs = us
		suave = MapeamentoDeMovimento.suavizar(suave, alvo,
				MapeamentoDeMovimento.alfa(dt, suavizacaoMs))
		publicarRolagem(suave)
		return null
	}

	private fun publicarRolagem(rad: Float)
	{
		rolagemPublicada = rad
		rolagemValida = true
		diagGraus = Math.toDegrees(rad.toDouble()).toFloat()
		diagCima = cima
		diagLateral = lateral
	}

	private fun acharControle(): InputDevice?
	{
		if(Build.VERSION.SDK_INT < Build.VERSION_CODES.S)
			return null
		val todos = InputDevice.getDeviceIds().toList().mapNotNull { InputDevice.getDevice(it) }
		fun temAcel(d: InputDevice) = d.sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null
		val comSensor = todos.filter { temAcel(it) }
		// O bit SOURCE_SENSOR falta em alguns drivers do Quest. O acelerometro
		// no proprio dispositivo e o que importa, e o nome DualSense ganha de
		// um Touch que tambem tem sensor.
		return comSensor.firstOrNull { it.name.contains("DualSense", ignoreCase = true) }
			?: comSensor.firstOrNull {
				it.sources and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD
			}
			?: comSensor.firstOrNull()
	}

	/** O Madgwick do chiaki, linha a linha, com o giro de 90 graus em x dele. */
	private class Madgwick
	{
		private var w = COS_1_4_PI; private var x = SIN_1_4_PI; private var y = 0f; private var z = 0f
		private var amostra = 0
		private var ultimoUs = 0L

		fun reiniciar()
		{
			w = COS_1_4_PI; x = SIN_1_4_PI; y = 0f; z = 0f
			amostra = 0
		}

		fun atualizar(gx: Float, gy: Float, gz: Float, ax0: Float, ay0: Float, az0: Float, us: Long)
		{
			amostra++
			if(amostra <= 1)
			{
				ultimoUs = us
				return
			}
			val passo = ((us - ultimoUs).coerceIn(0L, 100_000L)) / 1_000_000f
			ultimoUs = us
			val beta = if(amostra < AQUECIMENTO) BETA_AQUECIMENTO else BETA
			var q0 = w; var q1 = x; var q2 = y; var q3 = z
			var d1 = 0.5f * (-q1 * gx - q2 * gy - q3 * gz)
			var d2 = 0.5f * (q0 * gx + q2 * gz - q3 * gy)
			var d3 = 0.5f * (q0 * gy - q1 * gz + q3 * gx)
			var d4 = 0.5f * (q0 * gz + q1 * gy - q2 * gx)
			if(!(ax0 == 0f && ay0 == 0f && az0 == 0f))
			{
				val n = 1f / sqrt(ax0 * ax0 + ay0 * ay0 + az0 * az0)
				val ax = ax0 * n; val ay = ay0 * n; val az = az0 * n
				val _2q0 = 2f * q0; val _2q1 = 2f * q1; val _2q2 = 2f * q2; val _2q3 = 2f * q3
				val _4q0 = 4f * q0; val _4q1 = 4f * q1; val _4q2 = 4f * q2
				val _8q1 = 8f * q1; val _8q2 = 8f * q2
				val q0q0 = q0 * q0; val q1q1 = q1 * q1; val q2q2 = q2 * q2; val q3q3 = q3 * q3
				var s0 = _4q0 * q2q2 + _2q2 * ax + _4q0 * q1q1 - _2q1 * ay
				var s1 = _4q1 * q3q3 - _2q3 * ax + 4f * q0q0 * q1 - _2q0 * ay - _4q1 + _8q1 * q1q1 + _8q1 * q2q2 + _4q1 * az
				var s2 = 4f * q0q0 * q2 + _2q0 * ax + _4q2 * q3q3 - _2q3 * ay - _4q2 + _8q2 * q1q1 + _8q2 * q2q2 + _4q2 * az
				var s3 = 4f * q1q1 * q3 - _2q1 * ax + 4f * q2q2 * q3 - _2q2 * ay
				val m = s0 * s0 + s1 * s1 + s2 * s2 + s3 * s3
				if(m > 0.000001f)
				{
					val r = 1f / sqrt(m)
					s0 *= r; s1 *= r; s2 *= r; s3 *= r
					d1 -= beta * s0; d2 -= beta * s1; d3 -= beta * s2; d4 -= beta * s3
				}
			}
			q0 += d1 * passo; q1 += d2 * passo; q2 += d3 * passo; q3 += d4 * passo
			val r = 1f / sqrt(q0 * q0 + q1 * q1 + q2 * q2 + q3 * q3)
			q0 *= r; q1 *= r; q2 *= r; q3 *= r
			w = filtrar(q0, w); x = filtrar(q1, x); y = filtrar(q2, y); z = filtrar(q3, z)
		}

		/** O filtro de ruido do chiaki, igual ao do sistema de entrada do kernel. */
		private fun filtrar(atual: Float, anterior: Float): Float = when
		{
			atual < anterior + FUZZ / 2 && atual > anterior - FUZZ / 2 -> anterior
			atual < anterior + FUZZ && atual > anterior - FUZZ -> PESO * anterior + (1 - PESO) * atual
			atual < anterior + FUZZ * 2 && atual > anterior - FUZZ * 2 -> PESO_2X * anterior + (1 - PESO_2X) * atual
			else -> atual
		}

		/** x, y, z, w como o console espera: desfaz o giro de 90 graus em x. */
		fun paraOConsole(): FloatArray = floatArrayOf(
			COS_NEG_1_4_PI * x + SIN_NEG_1_4_PI * w,
			COS_NEG_1_4_PI * y - SIN_NEG_1_4_PI * z,
			COS_NEG_1_4_PI * z + SIN_NEG_1_4_PI * y,
			COS_NEG_1_4_PI * w - SIN_NEG_1_4_PI * x)
	}

	companion object
	{
		private const val SOURCE_SENSOR = 0x04000000
		private const val PERIODO_US = 4000
		private const val INTERVALO_ENVIO_NS = 4_000_000L

		private const val SIN_1_4_PI = 0.7071067811865475f
		private const val SIN_NEG_1_4_PI = -0.7071067811865475f
		private const val COS_1_4_PI = 0.7071067811865476f
		private const val COS_NEG_1_4_PI = 0.7071067811865476f
		private const val AQUECIMENTO = 30
		private const val BETA_AQUECIMENTO = 20f
		private const val BETA = 0.05f
		private const val FUZZ = 0.0007f
		private const val PESO = 0.75f
		private const val PESO_2X = 0.6f
	}
}
