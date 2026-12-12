// SPDX-License-Identifier: AGPL-3.0-only
package io.github.gblandro.p5m

/**
 * Conta do Logitech G29, sem Android: o mesmo numero no headset e no teste.
 *
 * O volante so toma o X esquerdo quando sai de uma zona curta no centro. O
 * acelerador e o freio so tomam R2 e L2 quando o pedal desce. No resto, o
 * DualSense segue inteiro.
 */
object MapeamentoDeVolante
{
	const val VID = 0x046d
	/** PS3, modo nativo, depois da troca de modo. E o que aceita mola e curso. */
	const val PID_NATIVO = 0xc24f
	/** Chave de cima na posicao PS4. Nao usa o protocolo da mola. */
	const val PID_PS4 = 0xc260
	/** Driving Force generico, antes da troca para o modo nativo. */
	const val PID_COMPAT = 0xc294

	/** Curso de fabrica do eixo quando o hardware nao aceitou o nosso numero. */
	const val CURSO_EIXO = 900
	const val ALCANCE_MIN = 180
	const val ALCANCE_MAX = 900
	const val ALCANCE_PADRAO = 270
	/** Mola confortavel, na escala 0..65535 do lg4ff. */
	const val MOLA = 0x4000
	/** Pedal abaixo disto ainda conta como solto, para o gatilho do DualSense valer. */
	const val ZONA_PEDAL = 8

	enum class Modo { NATIVO, PS4, COMPAT, OUTRO }

	class Leitura(
		val volante: Float,
		val acelerador: Int,
		val freio: Int,
		val embreagem: Int)

	class Mescla(
		val x: Short,
		val l2: Int,
		val r2: Int,
		val volanteAtivo: Boolean,
		val freioAtivo: Boolean,
		val gasAtivo: Boolean)

	fun modo(pid: Int) = when(pid)
	{
		PID_NATIVO -> Modo.NATIVO
		PID_PS4 -> Modo.PS4
		PID_COMPAT -> Modo.COMPAT
		else -> Modo.OUTRO
	}

	fun conhecido(vid: Int, pid: Int) =
		vid == VID && (pid == PID_NATIVO || pid == PID_PS4 || pid == PID_COMPAT)

	/** bcdDevice do G29 quando ele ainda se anuncia como Driving Force. */
	fun g29EmCompat(bcd: Int) =
		(bcd and 0xfff8) == 0x1350 || (bcd and 0xff00) == 0x8900

	/** Curso de hardware, 7 bytes, o mesmo comando do G25/G27/G29 no lg4ff. */
	fun comandoFaixa(graus: Int): ByteArray
	{
		val g = graus.coerceIn(40, 900)
		return byteArrayOf(
			0xf8.toByte(), 0x81.toByte(),
			(g and 0xff).toByte(), ((g shr 8) and 0xff).toByte(),
			0, 0, 0)
	}

	/**
	 * Mola de autocentro. Dois relatorios: o ajuste, e o que a liga.
	 * Magnitude 0 devolve so o desligar.
	 */
	fun comandosMola(magnitude: Int): List<ByteArray>
	{
		if(magnitude <= 0)
			return listOf(byteArrayOf(0xf5.toByte(), 0, 0, 0, 0, 0, 0))
		val m = magnitude.coerceIn(0, 65535)
		val brutoA: Long
		val brutoB: Long
		if(m <= 0xaaaa)
		{
			brutoA = 0x0cL * m
			brutoB = 0x80L * m
		}
		else
		{
			brutoA = (0x0cL * 0xaaaa) + 0x06L * (m - 0xaaaa)
			brutoB = (0x80L * 0xaaaa) + 0xffL * (m - 0xaaaa)
		}
		val a = (brutoA shr 1) / 0xaaaa
		val b = brutoB / 0xaaaa
		return listOf(
			byteArrayOf(0xfe.toByte(), 0x0d, a.toByte(), a.toByte(), b.toByte(), 0, 0),
			byteArrayOf(0x14, 0, 0, 0, 0, 0, 0))
	}

	/** Tira o G29 do modo Driving Force e o faz reaparecer como c24f. */
	fun comandosModoNativo(): List<ByteArray> = listOf(
		byteArrayOf(0xf8.toByte(), 0x0a, 0, 0, 0, 0, 0),
		byteArrayOf(0xf8.toByte(), 0x09, 0x05, 0x01, 0x01, 0, 0))

	/**
	 * Leitura crua do interrupt IN.
	 *
	 * Dois formatos conhecidos. O longo, de 48 bytes ou mais, traz o volante
	 * em 16 bits no offset 40 e os pedais em 16 bits logo depois, soltos no
	 * maximo. O curto, a partir de 8 bytes, traz o volante no offset 4 e os
	 * pedais em 8 bits, soltos em 255. Um byte de report id 0x01, quando e o
	 * primeiro, e pulado.
	 */
	fun interpretar(pacote: ByteArray): Leitura?
	{
		if(pacote.isEmpty())
			return null
		// O id 0x01 vem na frente quando o endpoint manda o relatorio inteiro
		// (64 bytes no nativo, 9 no curto). Um pacote de 63 bytes ja e a carga.
		val base = if(pacote[0] == 0x01.toByte() &&
				(pacote.size >= 64 || pacote.size in 9..16)) 1 else 0
		val n = pacote.size - base
		if(n >= 48)
		{
			val o = base + 40
			if(o + 8 > pacote.size)
				return null
			return Leitura(
				normalizar(u16(pacote, o), 65535),
				pedal16(u16(pacote, o + 2)),
				pedal16(u16(pacote, o + 4)),
				pedal16(u16(pacote, o + 6)))
		}
		if(n >= 8)
		{
			val o = base
			if(o + 8 > pacote.size)
				return null
			val emb = if(o + 8 < pacote.size) pacote[o + 8].toInt() and 0xff else 0xff
			return Leitura(
				normalizar(u16(pacote, o + 4), 65535),
				pedal8(pacote[o + 6].toInt() and 0xff),
				pedal8(pacote[o + 7].toInt() and 0xff),
				pedal8(emb))
		}
		return null
	}

	/** -1 esquerda, +1 direita, 0 no meio do eixo reportado. */
	fun normalizar(bruto: Int, maximo: Int): Float
	{
		if(maximo <= 0)
			return 0f
		val centro = maximo / 2f
		return ((bruto - centro) / centro).coerceIn(-1f, 1f)
	}

	fun pedal8(valor: Int) = (255 - valor.coerceIn(0, 255)).coerceIn(0, 255)

	fun pedal16(valor: Int) =
		((65535 - valor.coerceIn(0, 65535)) * 255 / 65535).coerceIn(0, 255)

	/**
	 * X do analogico para esta posicao do volante.
	 *
	 * [hardware] verdadeiro: o eixo ja cobre [alcance] graus, e a trava fisica
	 * e o fundo do stick. Falso: o eixo cobre 900 graus, e o fundo do stick
	 * chega em [alcance].
	 */
	fun stickX(volante: Float, alcance: Int, hardware: Boolean): Short
	{
		val graus = alcance.coerceIn(ALCANCE_MIN, ALCANCE_MAX)
		val meia = if(hardware) graus / 2f else CURSO_EIXO / 2f
		val zona = (3f / meia).coerceIn(0.004f, 0.06f)
		val fim = if(hardware) 1f else (graus.toFloat() / CURSO_EIXO)
		val mag = kotlin.math.abs(volante)
		if(mag <= zona || fim <= zona)
			return 0
		var t = ((mag - zona) / (fim - zona)).coerceIn(0f, 1f)
		if(volante < 0f)
			t = -t
		val v = (t * MapeamentoDeMovimento.EIXO_MAX).toInt()
		return v.coerceIn(-MapeamentoDeMovimento.EIXO_MAX, MapeamentoDeMovimento.EIXO_MAX).toShort()
	}

	fun mesclar(x: Short, l2: Int, r2: Int, leitura: Leitura?, alcance: Int, hardware: Boolean): Mescla
	{
		if(leitura == null)
			return Mescla(x, l2.coerceIn(0, 255), r2.coerceIn(0, 255), false, false, false)
		val wx = stickX(leitura.volante, alcance, hardware)
		val volante = wx.toInt() != 0
		val freio = if(leitura.freio >= ZONA_PEDAL) leitura.freio else 0
		val gas = if(leitura.acelerador >= ZONA_PEDAL) leitura.acelerador else 0
		return Mescla(
			if(volante) wx else x,
			if(freio > 0) freio else l2.coerceIn(0, 255),
			if(gas > 0) gas else r2.coerceIn(0, 255),
			volante, freio > 0, gas > 0)
	}

	private fun u16(b: ByteArray, i: Int) =
		(b[i].toInt() and 0xff) or ((b[i + 1].toInt() and 0xff) shl 8)
}
