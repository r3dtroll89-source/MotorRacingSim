// SPDX-License-Identifier: AGPL-3.0-only
package io.github.gblandro.p5m

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Conta pura do olhar da cabeca e da inclinacao do controle, nos dois eixos
 * que o console le como analogico.
 *
 * Nada de Android aqui: o mesmo numero tem de sair no headset e no teste, e
 * o caminho quente nao pode alocar. Quem chama reaproveita o array de quatro
 * eixos (X esquerdo, Y esquerdo, X direito, Y direito) e so troca os que o
 * modo ligado manda trocar.
 *
 * A inclinacao substitui o X esquerdo. O Y esquerdo so muda de tamanho
 * quando o ganho do analogico fisico nao e 1. O olhar soma no analogico
 * direito, ja limitado.
 */
object MapeamentoDeMovimento
{
	const val EIXO_MAX = 32767

	/**
	 * A partir daqui o dedo no analogico esquerdo passa a valer no lugar da
	 * inclinacao. 28% do curso: alem da zona morta de fabrica (10%) e alem de
	 * um esbarrão, e ainda longe do fundo.
	 */
	const val LIMIAR_FISICO = 9175

	/** Solta o analogico de volta para a inclinacao. Mais baixo que o limiar,
	 * para nao ficar piscando na fronteira. */
	const val SOLTAR_FISICO = 5243

	class Ajuste(
		val cabeca: Boolean,
		val sensCabeca: Float,
		val zonaCabecaRad: Float,
		val yawCheioRad: Float,
		val pitchCheioRad: Float,
		val inverterY: Boolean,
		val inclinacao: Boolean,
		val sensIncl: Float,
		val zonaInclRad: Float,
		val anguloCheioRad: Float,
		val inverterIncl: Boolean,
		/** Curva do olhar: 1 e linear, maior deixa o centro mais manso. */
		val expoOlhar: Float = 1.15f,
		/** Teto da cabeca, fração do curso do analogico, antes da sensibilidade. */
		val tetoOlhar: Float = 0.62f,
		/** Quanto a pose quieta demora a virar o novo reto, em ms. 0 segura o desvio. */
		val derivaMs: Float = 1800f,
		/** Filtro do eixo da cabeca, em ms. 0 entrega na hora. */
		val suaveMs: Float = 70f,
		/** Quanto o eixo da cabeca pode andar por segundo, em fração do curso. 0 nao limita. */
		val rampaPorSegundo: Float = 0f,
		/**
		 * Piso do analogico assim que o olhar sai da zona, em fração do curso.
		 * Um jogo come os primeiros 10 a 25 por cento; sem este piso, um olhar
		 * manso chega morto.
		 */
		val pisoOlhar: Float = 0.22f,
		/**
		 * Expoente da inclinacao. 1 e uma reta. Maior achata os primeiros
		 * graus e deixa a reta mais ingreme perto do angulo cheio.
		 */
		val expoIncl: Float = 1.9f)
	{
		val ativo: Boolean get() = cabeca || inclinacao
	}

	val DESLIGADO = Ajuste(false, 1f, 0f, 1f, 1f, false, false, 1f, 0f, 1f, false)

	fun radianos(graus: Float) = graus * 0.017453292f

	/**
	 * Gravidade no eixo que aponta para cima com o controle na pose de
	 * dirigir. Empate fica com Z: e o que o DualSense deitado (botoes para
	 * cima) reporta, e o que a documentacao do Android chama de "para fora
	 * da tela".
	 */
	fun cimaNoZ(ay: Float, az: Float) = abs(az) >= abs(ay)

	/**
	 * Rolagem em radianos, positiva quando o lado direito desce.
	 *
	 * O acelerometro em repouso aponta para cima. Com Z para cima, descer o
	 * lado direito joga essa leitura para -X; com Y para cima, o mesmo. O
	 * sinal negativo no X e o que faz os dois casos concordarem.
	 */
	fun rolagem(ax: Float, ay: Float, az: Float, cimaNoZ: Boolean): Float =
		if(cimaNoZ) atan2(-ax, az) else atan2(-ax, ay)

	/**
	 * Acelerometro em g, ou null se a amostra nao e gravidade parada.
	 *
	 * O Android documenta m/s². No Quest o mesmo sensor do DualSense as vezes
	 * ja chega em g (repouso ~1, e nao ~9,8). Dividir g por 9,8 outra vez
	 * deixava toda amostra abaixo do portao, a rolagem nunca armava e o
	 * analogico esquerdo, substituido por zero, tambem nao estercava.
	 */
	fun emGravidade(x: Float, y: Float, z: Float): FloatArray?
	{
		val g = FloatArray(3)
		return if(emGravidade(x, y, z, g)) g else null
	}

	/** Escreve g em [out] (3 floats). False se a amostra nao e gravidade parada. */
	fun emGravidade(x: Float, y: Float, z: Float, out: FloatArray): Boolean
	{
		val cru = sqrt(x * x + y * y + z * z)
		if(cru < 0.2f)
			return false
		if(cru > 3.5f)
		{
			out[0] = x / 9.80665f
			out[1] = y / 9.80665f
			out[2] = z / 9.80665f
		}
		else
		{
			out[0] = x
			out[1] = y
			out[2] = z
		}
		val m = sqrt(out[0] * out[0] + out[1] * out[1] + out[2] * out[2])
		return m >= 0.55f && m <= 1.6f
	}

	/**
	 * Qual eixo aponta para cima, e qual e o lateral do volante.
	 *
	 * Cima e o maior componente. O lateral, no repouso, e o que esta mais
	 * perto de zero; se os dois estao quietos, fica o X, que no DualSense e
	 * esquerda-direita. O eixo que sobra e o de frente, e uma inclinacao
	 * para a frente nao vira o volante.
	 */
	fun eixosDaGravidade(g: FloatArray): Pair<Int, Int>
	{
		var cima = 0
		if(abs(g[1]) > abs(g[cima]))
			cima = 1
		if(abs(g[2]) > abs(g[cima]))
			cima = 2
		val a = (cima + 1) % 3
		val b = (cima + 2) % 3
		val lateral = if(abs(g[a]) < 0.4f && abs(g[b]) < 0.4f)
		{
			if(cima != 0) 0 else if(abs(g[a]) <= abs(g[b])) a else b
		}
		else if(abs(g[a]) <= abs(g[b])) a else b
		return cima to lateral
	}

	/** Rolagem em radianos. Positiva quando o eixo lateral cresce com o de cima. */
	fun anguloNoPlano(g: FloatArray, cima: Int, lateral: Int): Float =
		atan2(g[lateral], g[cima])

	/**
	 * O eixo lateral escolhido no repouso nao se mexeu, e o outro sim:
	 * o volante esta no outro eixo. Devolve o novo lateral, ou o atual.
	 */
	fun lateralMelhor(g: FloatArray, g0: FloatArray, cima: Int, lateral: Int): Int
	{
		val outro = (0..2).first { it != cima && it != lateral }
		val dLat = abs(g[lateral] - g0[lateral])
		val dOut = abs(g[outro] - g0[outro])
		return if(dOut > dLat + 0.12f && dOut > 0.18f) outro else lateral
	}

	/** 1 quando nao ha o que filtrar; senao o passo de um filtro de primeira ordem. */
	fun alfa(dtSegundos: Float, tauMs: Float): Float
	{
		if(tauMs <= 0f || dtSegundos <= 0f)
			return 1f
		val a = 1f - exp(-dtSegundos / (tauMs * 0.001f))
		return when
		{
			a < 0f -> 0f
			a > 1f -> 1f
			else -> a
		}
	}

	fun suavizar(anterior: Float, alvo: Float, alfa: Float) =
		anterior + (alvo - anterior) * alfa

	/**
	 * Angulo para um eixo de [EIXO_MAX]. A zona morta e em radianos, antes da
	 * sensibilidade, para "2 graus" continuar sendo 2 graus quando se aumenta
	 * o ganho. A sensibilidade encurta o angulo que enche o eixo.
	 */
	fun anguloParaEixo(angulo: Float, cheio: Float, zona: Float, sens: Float, inverter: Boolean): Short
	{
		val mag = abs(angulo)
		if(mag <= zona || cheio <= zona)
			return 0
		var t = (mag - zona) / (cheio - zona) * sens
		if(t > 1f)
			t = 1f
		if(angulo < 0f)
			t = -t
		if(inverter)
			t = -t
		val v = (t * EIXO_MAX).toInt()
		return when
		{
			v > EIXO_MAX -> EIXO_MAX
			v < -EIXO_MAX -> -EIXO_MAX
			else -> v
		}.toShort()
	}

	fun somar(a: Short, b: Short): Short
	{
		val s = a.toInt() + b.toInt()
		return when
		{
			s > EIXO_MAX -> EIXO_MAX
			s < -EIXO_MAX -> -EIXO_MAX
			else -> s
		}.toShort()
	}

	fun fracaoParaEixo(f: Float): Short
	{
		val v = (f * EIXO_MAX).toInt()
		return when
		{
			v > EIXO_MAX -> EIXO_MAX.toShort()
			v < -EIXO_MAX -> (-EIXO_MAX).toShort()
			else -> v.toShort()
		}
	}

	/** Sobe liso de 0 a 1 entre [inicio] e [fim], sem degrau. */
	fun degrauSuave(inicio: Float, fim: Float, x: Float): Float
	{
		if(fim <= inicio)
			return if(x >= fim) 1f else 0f
		if(x <= inicio)
			return 0f
		if(x >= fim)
			return 1f
		val t = (x - inicio) / (fim - inicio)
		return t * t * (3f - 2f * t)
	}

	/**
	 * Fração de curso, de -1 a 1, para um desvio de olhar.
	 *
	 * A zona morta nao corta em degrau: uma fracao de grau faz o ganho nascer.
	 * [piso] e o analogico nesse instante, ja alem da zona morta do jogo, e
	 * dali a curva sobe ate [teto] vezes [sens]. Sem o piso, um olhar de
	 * poucos graus cabe inteiro na zona morta do jogo e a camera nao sai do lugar.
	 */
	fun respostaOlhar(angulo: Float, cheio: Float, zona: Float, expo: Float,
			teto: Float, sens: Float, piso: Float = 0.22f): Float
	{
		if(cheio <= 0.0001f)
			return 0f
		val mag = abs(angulo)
		if(mag <= 0.0005f)
			return 0f
		val ganho = (teto * sens).coerceIn(0f, 1f)
		if(ganho <= 0f)
			return 0f
		val chao = piso.coerceIn(0f, ganho)
		// Com zona zero, o piso nasce entre ~0,2° e ~0,7°, para o ruido da
		// pose nao empurrar a camera e um olhar de verdade ja passar.
		val borda = if(zona <= 0.0001f)
			degrauSuave(0.003f, 0.012f, mag)
		else
			degrauSuave(zona * 0.35f, zona * 1.15f, mag)
		if(borda <= 0f)
			return 0f
		val x = if(cheio <= zona) 1f
			else ((mag - zona) / (cheio - zona)).coerceIn(0f, 1f)
		val curva = x.toDouble().pow(expo.toDouble().coerceAtLeast(0.5)).toFloat()
		var t = (chao + (ganho - chao) * curva) * borda
		if(t > ganho)
			t = ganho
		if(t > 1f)
			t = 1f
		return if(angulo < 0f) -t else t
	}

	/**
	 * Fração de curso da inclinacao, de -1 a 1, saindo de zero.
	 *
	 * A zona morta e uma rampa curta, nao um corte. Depois dela a resposta e
	 * [x] elevado a [expo]: 1 e uma reta, e acima disso os primeiros graus
	 * quase nao mexem e a reta fica ingreme so perto do angulo cheio. [sens]
	 * encurta esse angulo. Nao ha piso: o valor nasce em zero e nao da salto.
	 */
	fun respostaInclinacao(angulo: Float, cheio: Float, zona: Float, sens: Float, expo: Float): Float
	{
		if(cheio <= 0.0001f)
			return 0f
		val mag = abs(angulo)
		if(mag <= 0.0005f)
			return 0f
		val ganho = sens.coerceAtLeast(0.05f)
		val alcance = (cheio / ganho).coerceAtLeast(0.02f)
		val inicio = if(zona <= 0.0001f) 0.003f else zona * 0.45f
		val x = ((mag - inicio) / (alcance - inicio).coerceAtLeast(0.0001f)).coerceIn(0f, 1f)
		val curva = x.toDouble().pow(expo.toDouble().coerceAtLeast(1.0)).toFloat()
		val borda = if(zona <= 0.0001f)
			degrauSuave(0.003f, 0.012f, mag)
		else
			degrauSuave(zona * 0.35f, zona * 1.15f, mag)
		if(borda <= 0f)
			return 0f
		var t = curva * borda
		if(t > 1f)
			t = 1f
		return if(angulo < 0f) -t else t
	}

	/**
	 * Multiplica um eixo pelo ganho do analogico fisico e corta em [EIXO_MAX].
	 * Ganho 1 devolve o mesmo valor, sem arredondar. Nao cria zona morta.
	 */
	fun escalarEixo(valor: Short, ganho: Float): Short
	{
		if(ganho == 1f)
			return valor
		val s = valor.toFloat() * ganho
		val v = if(s >= 0f) (s + 0.5f).toInt() else (s - 0.5f).toInt()
		return when
		{
			v > EIXO_MAX -> EIXO_MAX.toShort()
			v < -EIXO_MAX -> (-EIXO_MAX).toShort()
			else -> v.toShort()
		}
	}

	/**
	 * O olhar que o console recebe.
	 *
	 * O zero nao e o centro da tela para sempre. Ele acompanha a cabeca,
	 * devagar: virar produz um desvio, e ficar parado deixa o desvio morrer,
	 * em vez de a camera continuar girando com a cabeca torta. O filtro e a
	 * rampa impedem o pulo. Nada aqui aloca.
	 */
	class OlharEstado
	{
		private var pronto = false
		private var neutroYaw = 0f
		private var neutroPitch = 0f
		private var fx = 0f
		private var fy = 0f
		private var ultimoNs = 0L
		private var sx: Short = 0
		private var sy: Short = 0
		private var offYaw = 0f
		private var offPitch = 0f

		fun eixoX(): Short = sx
		fun eixoY(): Short = sy
		/** Desvio ainda nao acompanhado, em radianos. O painel mostra isto. */
		fun desvioYaw(): Float = offYaw
		fun desvioPitch(): Float = offPitch
		fun armado(): Boolean = pronto

		fun reiniciar()
		{
			pronto = false
			fx = 0f
			fy = 0f
			sx = 0
			sy = 0
			offYaw = 0f
			offPitch = 0f
			ultimoNs = 0L
		}

		fun atualizar(yaw: Float, pitch: Float, agoraNs: Long, a: Ajuste)
		{
			val dt = passar(agoraNs)
			if(!pronto)
			{
				neutroYaw = yaw
				neutroPitch = pitch
				pronto = true
				fx = 0f
				fy = 0f
				sx = 0
				sy = 0
				return
			}
			offYaw = yaw - neutroYaw
			offPitch = pitch - neutroPitch
			var ax = respostaOlhar(offYaw, a.yawCheioRad, a.zonaCabecaRad,
					a.expoOlhar, a.tetoOlhar, a.sensCabeca, a.pisoOlhar)
			var ay = respostaOlhar(offPitch, a.pitchCheioRad, a.zonaCabecaRad,
					a.expoOlhar, a.tetoOlhar, a.sensCabeca, a.pisoOlhar)
			// Olhar para cima e o analogico para cima, eixo negativo, salvo invertido.
			ay = if(a.inverterY) ay else -ay
			val alfaS = alfa(dt, a.suaveMs)
			var nx = suavizar(fx, ax, alfaS)
			var ny = suavizar(fy, ay, alfaS)
			if(a.rampaPorSegundo > 0f && dt > 0f)
			{
				val passo = a.rampaPorSegundo * dt
				nx = fx + (nx - fx).coerceIn(-passo, passo)
				ny = fy + (ny - fy).coerceIn(-passo, passo)
			}
			fx = nx
			fy = ny
			if(a.derivaMs > 0f)
			{
				val ad = alfa(dt, a.derivaMs)
				neutroYaw = suavizar(neutroYaw, yaw, ad)
				neutroPitch = suavizar(neutroPitch, pitch, ad)
			}
			sx = fracaoParaEixo(fx)
			sy = fracaoParaEixo(fy)
		}

		/** Rastreio sumiu: o eixo volta para o centro, e o proximo olhar recomeca do zero. */
		fun soltar(agoraNs: Long, a: Ajuste)
		{
			val dt = passar(agoraNs)
			val alfaS = alfa(dt, if(a.suaveMs > 0f) a.suaveMs else 40f)
			fx = suavizar(fx, 0f, alfaS)
			fy = suavizar(fy, 0f, alfaS)
			sx = fracaoParaEixo(fx)
			sy = fracaoParaEixo(fy)
			offYaw = 0f
			offPitch = 0f
			pronto = false
		}

		private fun passar(agoraNs: Long): Float
		{
			val dt = if(ultimoNs == 0L) 0f
				else (agoraNs - ultimoNs).coerceIn(0L, 80_000_000L) / 1_000_000_000f
			ultimoNs = agoraNs
			return dt
		}
	}

	/**
	 * Aplica os dois modos em [eixos], que entra com o analogico fisico (ja
	 * calibrado) e sai com o que vai ao console.
	 *
	 * @return true enquanto o dedo segurou o X esquerdo. O chamador devolve
	 * esse valor na proxima leitura: e a histerese do limiar.
	 */
	@Suppress("UNUSED_PARAMETER")
	fun aplicar(eixos: ShortArray, yaw: Float, pitch: Float, olharValido: Boolean,
			rolagem: Float, rolagemValida: Boolean, fisicoNoX: Boolean, a: Ajuste,
			ganhoEsquerdo: Float = 1f): Boolean
	{
		val cruX = eixos[0]
		val cruY = eixos[1]
		var segurou = false
		var tiltNoX = false
		if(a.inclinacao && rolagemValida)
		{
			val ang = if(a.inverterIncl) -rolagem else rolagem
			val virtual = fracaoParaEixo(respostaInclinacao(ang, a.anguloCheioRad,
					a.zonaInclRad, a.sensIncl, a.expoIncl))
			// O limiar olha o curso cru. O ganho do analogico nao pode fazer
			// um toque leve roubar o volante, nem um ganho baixo impedir a mao.
			val absF = abs(cruX.toInt())
			// Inclinacao parada nao pode apagar um analogico que a mao esta
			// usando: se o eixo medido estiver errado, o volante ficaria morto.
			val tiltParado = abs(virtual.toInt()) < 800
			segurou = if(fisicoNoX) absF > SOLTAR_FISICO else absF > LIMIAR_FISICO
			if(!segurou && !(tiltParado && absF > 1200))
			{
				eixos[0] = virtual
				tiltNoX = true
			}
			else if(tiltParado && absF > 1200)
				segurou = true
		}
		if(!tiltNoX)
			eixos[0] = escalarEixo(cruX, ganhoEsquerdo)
		eixos[1] = escalarEixo(cruY, ganhoEsquerdo)
		// A cabeca nao entra aqui. Ela tem estado (o reto que acompanha o
		// olhar, o filtro e a rampa) e vive em [OlharEstado], para um olhar
		// parado nao deixar a camera girando.
		return segurou
	}
}
