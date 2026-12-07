// SPDX-License-Identifier: AGPL-3.0-only
package io.github.gblandro.p5m

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.exp

/**
 * Conta pura do olhar da cabeca e da inclinacao do controle, nos dois eixos
 * que o console le como analogico.
 *
 * Nada de Android aqui: o mesmo numero tem de sair no headset e no teste, e
 * o caminho quente nao pode alocar. Quem chama reaproveita o array de quatro
 * eixos (X esquerdo, Y esquerdo, X direito, Y direito) e so troca os que o
 * modo ligado manda trocar.
 *
 * O Y esquerdo nao e tocado. A inclinacao substitui o X esquerdo; o olhar
 * soma no analogico direito, ja limitado.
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
		val inverterIncl: Boolean)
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

	/**
	 * Aplica os dois modos em [eixos], que entra com o analogico fisico (ja
	 * calibrado) e sai com o que vai ao console.
	 *
	 * @return true enquanto o dedo segurou o X esquerdo. O chamador devolve
	 * esse valor na proxima leitura: e a histerese do limiar.
	 */
	fun aplicar(eixos: ShortArray, yaw: Float, pitch: Float, olharValido: Boolean,
			rolagem: Float, rolagemValida: Boolean, fisicoNoX: Boolean, a: Ajuste): Boolean
	{
		var segurou = false
		if(a.inclinacao && rolagemValida)
		{
			val ang = if(a.inverterIncl) -rolagem else rolagem
			val virtual = anguloParaEixo(ang, a.anguloCheioRad, a.zonaInclRad, a.sensIncl, false)
			val absF = abs(eixos[0].toInt())
			segurou = if(fisicoNoX) absF > SOLTAR_FISICO else absF > LIMIAR_FISICO
			if(!segurou)
				eixos[0] = virtual
		}
		if(a.cabeca && olharValido)
		{
			// Olhar para cima e o analogico para cima. No Android, para cima
			// e eixo negativo (AXIS_RZ positivo aponta para baixo). Inverter
			// desfaz isso, para o jogo que ja nasce invertido.
			val hx = anguloParaEixo(yaw, a.yawCheioRad, a.zonaCabecaRad, a.sensCabeca, false)
			val hy = anguloParaEixo(pitch, a.pitchCheioRad, a.zonaCabecaRad, a.sensCabeca, !a.inverterY)
			eixos[2] = somar(eixos[2], hx)
			eixos[3] = somar(eixos[3], hy)
		}
		return segurou
	}
}
