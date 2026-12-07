package io.github.gblandro.p5m

import kotlin.math.abs

fun main() {
    val m = MapeamentoDeMovimento
    check(m.anguloParaEixo(0f, 1f, 0.1f, 1f, false) == 0.toShort())
    check(m.anguloParaEixo(0.1f, 1f, 0.1f, 1f, false) == 0.toShort())
    check(m.anguloParaEixo(-0.1f, 1f, 0.1f, 1f, false) == 0.toShort())
    val quase = m.anguloParaEixo(0.11f, 1f, 0.1f, 1f, false).toInt()
    check(quase in 1..800) { quase }
    check(m.anguloParaEixo(1f, 1f, 0f, 1f, false).toInt() == m.EIXO_MAX)
    check(m.anguloParaEixo(-1f, 1f, 0f, 1f, false).toInt() == -m.EIXO_MAX)
    check(m.anguloParaEixo(2f, 1f, 0f, 1f, false).toInt() == m.EIXO_MAX)
    check(m.anguloParaEixo(0.5f, 1f, 0f, 2f, false).toInt() == m.EIXO_MAX)
    check(m.anguloParaEixo(0.25f, 1f, 0f, 2f, false).toInt() == m.EIXO_MAX / 2)
    check(m.anguloParaEixo(1f, 1f, 0f, 1f, true).toInt() == -m.EIXO_MAX)
    println("PASS: angle map has a deadzone, a full-scale angle, sensitivity and invert")

    check(m.somar(20000, 20000).toInt() == m.EIXO_MAX)
    check(m.somar(-20000, -20000).toInt() == -m.EIXO_MAX)
    check(m.somar(1000, -300).toInt() == 700)
    check(m.somar(0, 0).toInt() == 0)
    println("PASS: stick sum clamps at both ends and keeps the sign")

    val eixos = ShortArray(4)
    fun zerar() { eixos[0] = 0; eixos[1] = 400; eixos[2] = 0; eixos[3] = 0 }
    val pequeno = abs(m.respostaOlhar(0.1f, 1f, 0f, 1.85f, 1f, 1f))
    val cheio = abs(m.respostaOlhar(1f, 1f, 0f, 1.85f, 1f, 1f))
    check(pequeno < cheio * 0.05f) { "$pequeno vs $cheio" }
    check(abs(m.respostaOlhar(3f, 1f, 0f, 1.85f, 0.28f, 1f)) <= 0.281f)
    val antes = abs(m.respostaOlhar(0.04f, 1f, 0.1f, 1f, 1f, 1f))
    val depois = abs(m.respostaOlhar(0.16f, 1f, 0.1f, 1f, 1f, 1f))
    check(depois - antes < 0.2f) { "$antes -> $depois" }
    println("PASS: head curve is soft in the middle, capped, and has no deadzone step")

    val macio = MapeamentoDeMovimento.Ajuste(true, 0.65f, 0f, 1f, 1f, false, false, 1f, 0f, 1f, false,
            1.85f, 0.28f, 400f, 0f, 0f)
    val olhar = MapeamentoDeMovimento.OlharEstado()
    var t = 1_000_000_000L
    olhar.atualizar(0f, 0f, t, macio)
    check(olhar.eixoX().toInt() == 0)
    t += 20_000_000L
    olhar.atualizar(0.5f, 0.4f, t, macio)
    val meioX = olhar.eixoX().toInt()
    val meioY = olhar.eixoY().toInt()
    check(meioX > 200) { meioX }
    check(meioY < -200) { meioY }
    repeat(40) { t += 50_000_000L; olhar.atualizar(0.5f, 0.4f, t, macio) }
    check(abs(olhar.eixoX().toInt()) < meioX / 4) { olhar.eixoX() }
    println("PASS: a held gaze eases the camera and then lets it settle")

    val direto = MapeamentoDeMovimento.Ajuste(true, 1f, 0f, 1f, 1f, true, false, 1f, 0f, 1f, false,
            1f, 1f, 0f, 0f, 0f)
    val seco = MapeamentoDeMovimento.OlharEstado()
    t = 2_000_000_000L
    seco.atualizar(0f, 0f, t, direto)
    t += 16_000_000L
    seco.atualizar(1f, 1f, t, direto)
    check(seco.eixoX().toInt() > 30000) { seco.eixoX() }
    check(seco.eixoY().toInt() > 30000) { seco.eixoY() }
    zerar()
    eixos[2] = 20000
    eixos[3] = -20000
    eixos[2] = m.somar(eixos[2], seco.eixoX())
    eixos[3] = m.somar(eixos[3], seco.eixoY())
    check(eixos[2].toInt() == m.EIXO_MAX && eixos[1].toInt() == 400)
    println("PASS: direct feel can still reach a full stick, and the physical stick adds")

    val tilt = MapeamentoDeMovimento.Ajuste(false, 1f, 0f, 1f, 1f, false, true, 1f, 0f, 1f, false)
    zerar()
    var segurou = m.aplicar(eixos, 0f, 0f, false, 1f, true, false, tilt)
    check(!segurou && eixos[0].toInt() == m.EIXO_MAX && eixos[1].toInt() == 400)
    zerar()
    eixos[0] = 1000
    segurou = m.aplicar(eixos, 0f, 0f, false, 1f, true, false, tilt)
    check(!segurou && eixos[0].toInt() == m.EIXO_MAX)
    zerar()
    eixos[0] = 10000
    segurou = m.aplicar(eixos, 0f, 0f, false, 1f, true, false, tilt)
    check(segurou && eixos[0].toInt() == 10000)
    segurou = m.aplicar(eixos, 0f, 0f, false, 1f, true, segurou, tilt)
    check(segurou && eixos[0].toInt() == 10000)
    eixos[0] = 6000
    segurou = m.aplicar(eixos, 0f, 0f, false, 1f, true, true, tilt)
    check(segurou && eixos[0].toInt() == 6000)
    eixos[0] = 4000
    segurou = m.aplicar(eixos, 0f, 0f, false, 1f, true, true, tilt)
    check(!segurou && eixos[0].toInt() == m.EIXO_MAX)
    eixos[0] = 6000
    segurou = m.aplicar(eixos, 0f, 0f, false, 1f, true, false, tilt)
    check(!segurou && eixos[0].toInt() == m.EIXO_MAX)
    zerar()
    eixos[0] = 2500
    m.aplicar(eixos, 0f, 0f, false, 0f, true, false, tilt)
    check(eixos[0].toInt() == 2500)
    zerar()
    eixos[0] = 2500
    m.aplicar(eixos, 0f, 0f, false, 1f, false, false, tilt)
    check(eixos[0].toInt() == 2500)
    println("PASS: idle tilt does not erase the stick, and tilt stays off until the IMU is valid")

    val g = m.emGravidade(0f, 0f, 9.81f)!!
    check(abs(g[2] - 1f) < 0.05f)
    check(m.emGravidade(0f, 0.2f, 0f) == null)
    val repouso = m.emGravidade(0.05f, 0.08f, 0.99f)!!
    val (cima, lateral) = m.eixosDaGravidade(repouso)
    check(cima == 2 && lateral == 0) { "$cima $lateral" }
    val jaEmG = m.emGravidade(0.42f, 0f, 0.91f)!!
    check(m.anguloNoPlano(jaEmG, cima, lateral) > 0.3f)
    val g0 = floatArrayOf(0f, 0f, 1f)
    val girouEmY = floatArrayOf(0f, 0.6f, 0.8f)
    check(m.lateralMelhor(girouEmY, g0, 2, 0) == 1)
    check(m.lateralMelhor(jaEmG, g0, 2, 0) == 0)
    println("PASS: gravity units, roll axis, and a wrong axis get corrected")
    zerar()
    val invertido = MapeamentoDeMovimento.Ajuste(false, 1f, 0f, 1f, 1f, false, true, 1f, 0f, 1f, true)
    m.aplicar(eixos, 0f, 0f, false, 1f, true, false, invertido)
    check(eixos[0].toInt() == -m.EIXO_MAX)
    println("PASS: tilt replaces left X, the stick overrides with hysteresis, left Y stays")

    check(m.cimaNoZ(0.2f, 0.9f))
    check(!m.cimaNoZ(0.9f, 0.2f))
    check(m.cimaNoZ(0.5f, 0.5f))
    check(abs(m.rolagem(0f, 0f, 1f, true)) < 1e-5f)
    check(m.rolagem(-0.5f, 0f, 0.8660254f, true) > 0.4f)
    check(abs(m.rolagem(0f, 0.5f, 0.8660254f, true)) < 1e-4f)
    check(abs(m.rolagem(0f, 1f, 0f, false)) < 1e-5f)
    check(m.rolagem(-0.5f, 0.8660254f, 0f, false) > 0.4f)
    println("PASS: roll is zero when level, positive when the right side drops, and pitch does not steer")

    check(m.alfa(0.004f, 0f) == 1f)
    check(m.alfa(0f, 40f) == 1f)
    val a = m.alfa(0.004f, 40f)
    check(a in 0.05f..0.2f) { a }
    val meio = m.suavizar(0f, 1f, 0.25f)
    check(abs(meio - 0.25f) < 1e-5f)
    check(m.suavizar(0.25f, 1f, 1f) == 1f)
    println("PASS: smoothing is a one-pole step, instant when the time constant is zero")

    zerar()
    check(!m.aplicar(eixos, 1f, 1f, true, 1f, true, false, m.DESLIGADO))
    check(eixos[0].toInt() == 0 && eixos[2].toInt() == 0 && eixos[3].toInt() == 0 && eixos[1].toInt() == 400)
    println("PASS: both modes off leaves the physical sticks alone")
}

@Suppress("unused")
private fun MapeamentoDeMovimento.Ajuste.copyInvert(y: Boolean) = MapeamentoDeMovimento.Ajuste(
    cabeca, sensCabeca, zonaCabecaRad, yawCheioRad, pitchCheioRad, y,
    inclinacao, sensIncl, zonaInclRad, anguloCheioRad, inverterIncl)
