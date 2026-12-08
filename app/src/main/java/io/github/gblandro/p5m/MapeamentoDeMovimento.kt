// SPDX-License-Identifier: AGPL-3.0-only
package io.github.gblandro.p5m

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.max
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

	/**
	 * Manopla: o controle e o guidao. A reta sobe quase junto com a rolagem,
	 * o curso cheio pede uma inclinacao funda, e o analogico tem peso.
	 * A folga come o tremor em volta de um angulo parado. O One Euro deixa
	 * o movimento lento liso e abre quando o golpe e grande, para nao
	 * atrasar por cima da rampa. A rampa e o que impede o estalo: o curso
	 * cheio leva pelo menos [MANOPLA_RAMPA_MS].
	 */
	const val MANOPLA_EXPO = 1.2f
	const val MANOPLA_CHEIO_GRAUS = 45f
	const val MANOPLA_ZONA_GRAUS = 1f
	/** Para cada lado. Um tremor menor que isto, com o angulo seguro, nao mexe. */
	const val MANOPLA_FOLGA_GRAUS = 0.6f
	/** Corte em repouso, em Hz. 2 Hz da cerca de 80 ms. */
	const val MANOPLA_CORTE_HZ = 2.0f
	/** Hz a mais por cada curso por segundo de velocidade. */
	const val MANOPLA_BETA = 0.5f
	const val MANOPLA_CORTE_DER_HZ = 1.0f
	/**
	 * O quanto ainda falta de curso vira velocidade (curso dividido por isto,
	 * em segundos). Sem isso o corte fecha no meio do golpe e o fim rasteja
	 * depois que a rampa ja teria chegado.
	 */
	const val MANOPLA_TAU_ERRO = 0.08f
	const val MANOPLA_RAMPA_MS = 280f
	const val MANOPLA_RAMPA_POR_SEGUNDO = 1000f / MANOPLA_RAMPA_MS
	/**
	 * O degrau de suavizacao do lancador, na manopla, so muda o corte.
	 * 1 e o peso desenhado (o degrau "light"). A rampa e a folga ficam.
	 */
	val MANOPLA_ESCALA_SUAVE = floatArrayOf(0.45f, 1f, 1.35f, 1.8f)

	/** Angulo cheio da manopla. A faixa padrao do lancador vira [MANOPLA_CHEIO_GRAUS]. */
	fun cheioManoplaRad(faixaGraus: Float, faixaPadraoGraus: Float): Float =
		radianos(MANOPLA_CHEIO_GRAUS * (faixaGraus / faixaPadraoGraus))

	/** Zona morta da manopla. A zona padrao do lancador vira [MANOPLA_ZONA_GRAUS]. */
	fun zonaManoplaRad(mortaGraus: Float, mortaPadraoGraus: Float): Float =
		if(mortaGraus <= 0f || mortaPadraoGraus <= 0f) 0f
		else radianos(MANOPLA_ZONA_GRAUS * (mortaGraus / mortaPadraoGraus))

	/** Corte minimo do One Euro da manopla, em Hz, para o degrau de suavizacao. */
	fun corteManopla(indiceSuave: Int): Float
	{
		val i = indiceSuave.coerceIn(0, MANOPLA_ESCALA_SUAVE.size - 1)
		return MANOPLA_CORTE_HZ / MANOPLA_ESCALA_SUAVE[i]
	}

	/**
	 * Guinada em volta da gravidade. O giroscopio nao tem um norte, entao o
	 * angulo e a integral da taxa. O vies se mede com o controle parado. O
	 * vazamento so puxa para o reto quando o angulo ja esta perto do centro:
	 * uma curva segurada nao desfaz. O teto corta o que passa do curso cheio,
	 * para um giro a mais nao virar um desvio escondido na volta.
	 */
	const val GUINADA_PARADO = 0.05f
	const val GUINADA_BIAS_S = 0.35f
	const val GUINADA_BIAS_TAU_MS = 3000f
	const val GUINADA_VAZAMENTO_MS = 8000f
	const val GUINADA_VAZAMENTO_GRAUS = 5f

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
		val expoIncl: Float = 1.9f,
		/**
		 * Manopla. O [InclinacaoEstado] filtra o curso: folga, One Euro e
		 * rampa. As outras curvas ignoram os campos abaixo.
		 */
		val manopla: Boolean = false,
		/** Corte minimo do One Euro, em Hz. 0 entrega o curso sem esse filtro. */
		val corteMinHz: Float = 0f,
		val betaEuro: Float = 0f,
		val corteDerHz: Float = 1f,
		/** Curso maximo por segundo. 0 nao limita. O cheio leva 1/isto segundos. */
		val rampaInclPorSegundo: Float = 0f,
		/** Folga da manopla, em radianos, para cada lado de um angulo parado. */
		val folgaRad: Float = 0f,
		/** Segundos. O erro de curso que ainda falta entra na velocidade do One Euro. */
		val tauErroSeg: Float = MANOPLA_TAU_ERRO)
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
	 * Taxa de guinada em rad/s, em volta do vetor de gravidade (ax, ay, az),
	 * que aponta para cima. Positiva quando o controle gira no sentido do
	 * relogio visto de cima: o lado direito vai para longe, como torcer o
	 * guidao para a direita. Giro de arfagem ou de rolagem, perpendicular
	 * a esse vetor, da zero.
	 */
	fun taxaGuinada(gx: Float, gy: Float, gz: Float, ax: Float, ay: Float, az: Float): Float
	{
		val m2 = ax * ax + ay * ay + az * az
		if(m2 < 0.04f)
			return 0f
		val inv = 1f / sqrt(m2)
		return -(gx * ax + gy * ay + gz * az) * inv
	}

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

	/** Passo de um passa-baixa cujo corte esta em Hz. 0 Hz entrega na hora. */
	fun alfaHz(dtSegundos: Float, hz: Float): Float
	{
		if(hz <= 0f || dtSegundos <= 0f)
			return 1f
		val tau = 1f / (6.2831855f * hz)
		val a = 1f - exp(-dtSegundos / tau)
		return when
		{
			a < 0f -> 0f
			a > 1f -> 1f
			else -> a
		}
	}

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
	 * Peso da manopla. A folga segura um angulo parado, o One Euro alisa o
	 * que anda devagar, e a rampa limita o quao rapido o curso pode encher.
	 * Nada aqui aloca. As outras curvas nao usam este estado.
	 */
	class InclinacaoEstado
	{
		private var viuTempo = false
		private var ultimoNs = 0L
		private var aceito = 0f
		private var soma = 0f
		private var amostras = 0
		private var parado = 0f
		private var xEuro = 0f
		private var xPrev = 0f
		private var dxHat = 0f
		private var curso = 0f

		fun fracao(): Float = curso
		/** Angulo que a curva esta usando, em radianos. O tremor menor que a folga nao entra. */
		fun anguloAceito(): Float = aceito

		fun reiniciar()
		{
			viuTempo = false
			ultimoNs = 0L
			aceito = 0f
			soma = 0f
			amostras = 0
			parado = 0f
			xEuro = 0f
			xPrev = 0f
			dxHat = 0f
			curso = 0f
		}

		/** Amostra invalida: segura o curso e o relogio, para o proximo dt nao dar um pulo. */
		fun segurar(agoraNs: Long)
		{
			if(viuTempo)
				ultimoNs = agoraNs
		}

		/**
		 * Fração de curso, de -1 a 1, para esta rolagem ja com o sinal do inverter.
		 * A primeira chamada so arma o relogio: o curso nasce em zero e a rampa
		 * e que o leva ate a inclinacao.
		 */
		fun atualizar(anguloAlvo: Float, agoraNs: Long, a: Ajuste): Float
		{
			val dt = if(!viuTempo) 0f
				else (agoraNs - ultimoNs).coerceIn(0L, 80_000_000L) / 1_000_000_000f
			viuTempo = true
			ultimoNs = agoraNs
			aceitar(anguloAlvo, dt, a.folgaRad)
			val cru = respostaInclinacao(aceito, a.anguloCheioRad, a.zonaInclRad, a.sensIncl, a.expoIncl)
			val suave = if(a.corteMinHz > 0f && dt > 0f) euro(cru, dt, a)
				else
				{
					if(dt <= 0f)
						xPrev = cru
					cru
				}
			if(dt > 0f && a.rampaInclPorSegundo > 0f)
			{
				val passo = a.rampaInclPorSegundo * dt
				curso += (suave - curso).coerceIn(-passo, passo)
			}
			else if(dt > 0f)
				curso = suave
			return curso
		}

		private fun aceitar(anguloAlvo: Float, dt: Float, folga: Float)
		{
			if(folga <= 0f)
			{
				aceito = anguloAlvo
				return
			}
			if(abs(anguloAlvo - aceito) > folga)
			{
				aceito = anguloAlvo
				soma = 0f
				amostras = 0
				parado = 0f
				return
			}
			if(dt <= 0f)
				return
			soma += anguloAlvo
			amostras += 1
			parado += dt
			// Um angulo que ficou quieto passa a ser o centro da folga, dos
			// dois lados. Sem isto a folga fica encostada numa borda e o
			// tremor daquele lado ainda mexe.
			if(parado >= 0.05f && amostras >= 3)
			{
				aceito = soma / amostras
				soma = 0f
				amostras = 0
				parado = 0f
			}
		}

		private fun euro(cru: Float, dt: Float, a: Ajuste): Float
		{
			val dx = (cru - xPrev) / dt
			xPrev = cru
			dxHat += (dx - dxHat) * alfaHz(dt, a.corteDerHz)
			val falta = abs(cru - xEuro) / a.tauErroSeg.coerceAtLeast(0.02f)
			val vel = max(abs(dxHat), falta)
			val corte = a.corteMinHz + a.betaEuro * vel
			xEuro += (cru - xEuro) * alfaHz(dt, corte)
			return xEuro
		}
	}

	/**
	 * Integral da guinada. Nada aloca. O vies fica entre um [reiniciar] e
	 * outro: recentrar zera o angulo, nao o que o giroscopio mede parado.
	 */
	class GuinadaEstado
	{
		var angulo = 0f
			private set
		var bias = 0f
			private set
		private var somaBias = 0f
		private var pesoBias = 0f
		var biasPronto = false
			private set

		/** O angulo volta a zero. O vies medido continua valendo. */
		fun reiniciar()
		{
			angulo = 0f
		}

		/**
		 * [taxa] ja tem o sinal de [taxaGuinada], em rad/s. [moduloGiro] e o
		 * tamanho do giroscopio, tambem em rad/s. [tetoRad] corta o angulo;
		 * zero nao corta.
		 */
		fun atualizar(taxa: Float, moduloGiro: Float, dt: Float, tetoRad: Float): Float
		{
			val passo = when
			{
				dt < 0f -> 0f
				dt > 0.05f -> 0.05f
				else -> dt
			}
			val parado = moduloGiro < GUINADA_PARADO
			if(parado && passo > 0f)
			{
				if(!biasPronto)
				{
					somaBias += taxa * passo
					pesoBias += passo
					if(pesoBias >= GUINADA_BIAS_S)
					{
						bias = somaBias / pesoBias
						biasPronto = true
					}
				}
				else
					bias = suavizar(bias, taxa, alfa(passo, GUINADA_BIAS_TAU_MS))
			}
			else if(!parado && !biasPronto)
			{
				somaBias = 0f
				pesoBias = 0f
			}
			if(passo > 0f)
				angulo += (taxa - bias) * passo
			if(tetoRad > 0.001f)
				angulo = angulo.coerceIn(-tetoRad, tetoRad)
			val janela = radianos(GUINADA_VAZAMENTO_GRAUS)
			if(parado && biasPronto && abs(angulo) < janela && passo > 0f)
				angulo = suavizar(angulo, 0f, alfa(passo, GUINADA_VAZAMENTO_MS))
			return angulo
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
			ganhoEsquerdo: Float = 1f, estadoIncl: InclinacaoEstado? = null,
			agoraNs: Long = 0L): Boolean
	{
		val cruX = eixos[0]
		val cruY = eixos[1]
		var segurou = false
		var tiltNoX = false
		if(a.inclinacao && rolagemValida)
		{
			val ang = if(a.inverterIncl) -rolagem else rolagem
			val fracao = if(a.manopla && estadoIncl != null)
				estadoIncl.atualizar(ang, agoraNs, a)
			else
				respostaInclinacao(ang, a.anguloCheioRad, a.zonaInclRad, a.sensIncl, a.expoIncl)
			val virtual = fracaoParaEixo(fracao)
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
		else if(a.inclinacao && a.manopla && estadoIncl != null)
			estadoIncl.segurar(agoraNs)
		if(!tiltNoX)
			eixos[0] = escalarEixo(cruX, ganhoEsquerdo)
		eixos[1] = escalarEixo(cruY, ganhoEsquerdo)
		// A cabeca nao entra aqui. Ela tem estado (o reto que acompanha o
		// olhar, o filtro e a rampa) e vive em [OlharEstado], para um olhar
		// parado nao deixar a camera girando.
		return segurou
	}
}
