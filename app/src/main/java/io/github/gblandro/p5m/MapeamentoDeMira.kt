// SPDX-License-Identifier: AGPL-3.0-only
package io.github.gblandro.p5m

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Mira da arma com o controle direito do Quest, sem Android: o mesmo numero
 * no headset e no teste.
 *
 * O jogo de console le o analogico direito como velocidade de camera, nao
 * como posicao. A pose entra dos dois jeitos. O termo absoluto e o yaw e o
 * pitch em relacao a pose recentrada: segurar o controle apontado para um
 * lado segura o analogico desse lado, e a camera gira nessa taxa. O termo de
 * taxa soma um pouco da velocidade angular, para um giro rapido chegar antes
 * do filtro e para a volta ao centro frear. Com a taxa em zero sobra so a
 * pose.
 *
 * Perto do centro os dois eixos saem em zero e quem chamou deixa o DualSense
 * passar, no mesmo criterio do volante. O gatilho do Quest so toma o R2
 * quando desce.
 *
 * Yaw positivo aponta para a direita. Pitch positivo aponta para cima. O
 * analogico vertical sai negativo para cima, como o olhar da cabeca, salvo
 * quando o Y esta invertido.
 */
object MapeamentoDeMira
{
	const val GRAUS_X = 40f
	const val GRAUS_Y = 28f
	const val ZONA = 1.5f
	const val SUAVE_MS = 40f
	const val EXPO = 1.4f
	const val FLICK = 0.35f
	/** Abaixo disto o gatilho do Quest ainda conta como solto. */
	const val ZONA_GATILHO = 0.06f
	/** Graus por segundo que enchem o termo de taxa, antes da mistura. */
	const val TAXA_CHEIA = 180f
	const val TAXA_ZONA = 8f
	/** Quanto a taxa sobe o corte do One Euro. Parado, o corte fica no do slider. */
	const val BETA = 0.04f
	const val CORTE_DER_HZ = 1.2f

	private const val GRAUS_POR_RAD = 57.29578f

	class Mescla(
		val x: Short,
		val y: Short,
		val r2: Int,
		val mira: Boolean,
		val gatilho: Boolean)

	/**
	 * Yaw e pitch, em graus, de [q] visto a partir do neutro [n].
	 * Os dois sao quaternions unitarios x, y, z, w, na convencao do OpenXR.
	 */
	fun desvioGraus(nx: Float, ny: Float, nz: Float, nw: Float,
			qx: Float, qy: Float, qz: Float, qw: Float, out: FloatArray)
	{
		val ix = -nx
		val iy = -ny
		val iz = -nz
		val iw = nw
		val x = iw * qx + ix * qw + iy * qz - iz * qy
		val y = iw * qy - ix * qz + iy * qw + iz * qx
		val z = iw * qz + ix * qy - iy * qx + iz * qw
		val w = iw * qw - ix * qx - iy * qy - iz * qz
		val fx = -2f * (x * z + w * y)
		val fy = -2f * (y * z - w * x)
		val fz = -1f + 2f * (x * x + y * y)
		val horiz = sqrt(fx * fx + fz * fz)
		out[0] = atan2(fx, -fz) * GRAUS_POR_RAD
		out[1] = atan2(fy, horiz) * GRAUS_POR_RAD
	}

	/** -1..1. Expo maior deixa o centro mais manso. 1 e uma reta. */
	fun eixo(angulo: Float, cheio: Float, zona: Float, expo: Float): Float
	{
		val mag = abs(angulo)
		if(mag <= zona || cheio <= zona)
			return 0f
		var t = ((mag - zona) / (cheio - zona)).coerceIn(0f, 1f)
		if(abs(expo - 1f) > 0.001f)
			t = t.pow(expo.coerceIn(0.4f, 3f))
		return if(angulo < 0f) -t else t
	}

	/**
	 * Deflexao -1..1 dos dois eixos. [out] e do chamador: isto roda a cada
	 * pulso e nao pode alocar.
	 */
	fun deflexao(yaw: Float, pitch: Float, taxaYaw: Float, taxaPitch: Float,
			grausX: Float, grausY: Float, zona: Float, expo: Float,
			inverterY: Boolean, flick: Float, out: FloatArray)
	{
		val mistura = flick.coerceIn(0f, 1f)
		var x = eixo(yaw, grausX, zona, expo)
		var y = eixo(pitch, grausY, zona, expo)
		if(mistura > 0f)
		{
			x += eixo(taxaYaw, TAXA_CHEIA, TAXA_ZONA, 1f) * mistura
			y += eixo(taxaPitch, TAXA_CHEIA, TAXA_ZONA, 1f) * mistura
		}
		if(!inverterY)
			y = -y
		out[0] = x.coerceIn(-1f, 1f)
		out[1] = y.coerceIn(-1f, 1f)
	}

	fun paraEixo(t: Float): Short
	{
		val v = (t * MapeamentoDeMovimento.EIXO_MAX).toInt()
		return v.coerceIn(-MapeamentoDeMovimento.EIXO_MAX, MapeamentoDeMovimento.EIXO_MAX).toShort()
	}

	/** -1 pede para deixar o R2 do DualSense como esta. */
	fun gatilho(valor: Float): Int
	{
		if(valor.isNaN() || valor < ZONA_GATILHO)
			return -1
		val t = ((valor - ZONA_GATILHO) / (1f - ZONA_GATILHO)).coerceIn(0f, 1f)
		val n = (t * 255f).toInt()
		return if(n <= 0) -1 else n.coerceIn(0, 255)
	}

	fun corteHz(ms: Float) = if(ms <= 0.5f) 0f else 1000f / (6.2831855f * ms)

	/**
	 * [gatilho] -1 deixa o R2. Com o analogico no centro, os dois eixos do
	 * DualSense seguem. Fora do centro os dois passam a ser da mira, mesmo
	 * que um deles seja zero: o polegar nao pode vazar no eixo que a arma
	 * segurou.
	 */
	fun mesclar(rx: Short, ry: Short, r2: Int, modo: Boolean, valida: Boolean,
			ax: Short, ay: Short, gatilho: Int): Mescla
	{
		val base = r2.coerceIn(0, 255)
		if(!modo || !valida)
			return Mescla(rx, ry, base, false, false)
		val stick = ax.toInt() != 0 || ay.toInt() != 0
		val gat = gatilho in 1..255
		return Mescla(
			if(stick) ax else rx,
			if(stick) ay else ry,
			if(gat) gatilho else base,
			stick, gat)
	}

	/**
	 * One Euro. Parado, o corte e o do slider e o ruido some. Em movimento o
	 * corte sobe com a taxa, e o giro nao fica atras do pulso.
	 */
	class Filtro
	{
		private var y = 0f
		private var anterior = 0f
		private var dy = 0f
		private var pronto = false

		fun reiniciar()
		{
			pronto = false
			y = 0f
			dy = 0f
		}

		fun taxa() = dy

		fun passo(x: Float, dt: Float, corteMinHz: Float, beta: Float, corteDerHz: Float): Float
		{
			if(!pronto || dt <= 1e-4f)
			{
				y = x
				anterior = x
				dy = 0f
				pronto = true
				return y
			}
			val inst = (x - anterior) / dt
			anterior = x
			dy += (inst - dy) * alfa(dt, corteDerHz)
			val corte = if(corteMinHz <= 0f) 0f else corteMinHz + beta * abs(dy)
			y += (x - y) * (if(corte <= 0f) 1f else alfa(dt, corte))
			return y
		}

		private fun alfa(dt: Float, hz: Float): Float
		{
			if(hz <= 0f)
				return 1f
			val tau = 1f / (6.2831855f * hz)
			return (1f - exp(-dt / tau)).coerceIn(0f, 1f)
		}
	}

	/**
	 * Estado do pulso. A pose de entrada e o quaternion aim no espaco LOCAL.
	 * A primeira amostra valida, e o clique do analogico do Quest, viram o
	 * neutro. Sem rastreio a saida zera e a mescla devolve o DualSense.
	 */
	class Estado
	{
		private val desvio = FloatArray(2)
		private val eixos = FloatArray(2)
		private val filtroYaw = Filtro()
		private val filtroPitch = Filtro()
		private var nx = 0f
		private var ny = 0f
		private var nz = 0f
		private var nw = 1f
		private var temNeutro = false
		private var cliqueAntes = false
		private var ultimoNs = 0L

		var yawGraus = 0f
		var pitchGraus = 0f
		var eixoX: Short = 0
		var eixoY: Short = 0
		/** -1 deixa o R2 do DualSense. */
		var gatilho = -1
		var rastreando = false
		var vista = false

		fun reiniciar()
		{
			temNeutro = false
			cliqueAntes = false
			ultimoNs = 0L
			filtroYaw.reiniciar()
			filtroPitch.reiniciar()
			yawGraus = 0f
			pitchGraus = 0f
			eixoX = 0
			eixoY = 0
			gatilho = -1
			rastreando = false
			vista = false
		}

		private fun recentrar(qx: Float, qy: Float, qz: Float, qw: Float)
		{
			nx = qx
			ny = qy
			nz = qz
			nw = qw
			temNeutro = true
			filtroYaw.reiniciar()
			filtroPitch.reiniciar()
			ultimoNs = 0L
			yawGraus = 0f
			pitchGraus = 0f
			eixoX = 0
			eixoY = 0
		}

		fun atualizar(qx: Float, qy: Float, qz: Float, qw: Float, valida: Boolean,
				gatilhoBruto: Float, clique: Boolean, agoraNs: Long,
				grausX: Float, grausY: Float, zona: Float, suaveMs: Float,
				expo: Float, inverterY: Boolean, flick: Float)
		{
			val norma = qw * qw + qx * qx + qy * qy + qz * qz
			if(!valida || norma < 0.5f)
			{
				rastreando = false
				eixoX = 0
				eixoY = 0
				gatilho = -1
				cliqueAntes = clique
				return
			}
			rastreando = true
			vista = true
			if((clique && !cliqueAntes) || !temNeutro)
				recentrar(qx, qy, qz, qw)
			cliqueAntes = clique
			desvioGraus(nx, ny, nz, nw, qx, qy, qz, qw, desvio)
			yawGraus = desvio[0]
			pitchGraus = desvio[1]
			val bruto = if(ultimoNs == 0L) 0f else (agoraNs - ultimoNs) / 1e9f
			ultimoNs = agoraNs
			val dt = if(bruto > 0.2f) 0f else bruto.coerceAtMost(0.05f)
			val corte = corteHz(suaveMs)
			val fy = filtroYaw.passo(yawGraus, dt, corte, BETA, CORTE_DER_HZ)
			val fp = filtroPitch.passo(pitchGraus, dt, corte, BETA, CORTE_DER_HZ)
			deflexao(fy, fp, filtroYaw.taxa(), filtroPitch.taxa(),
				grausX, grausY, zona, expo, inverterY, flick, eixos)
			eixoX = paraEixo(eixos[0])
			eixoY = paraEixo(eixos[1])
			gatilho = gatilho(gatilhoBruto)
		}
	}
}
