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
    val cabeca = MapeamentoDeMovimento.Ajuste(true, 1f, 0f, 1f, 1f, false, false, 1f, 0f, 1f, false)
    zerar()
    check(!m.aplicar(eixos, 1f, 1f, true, 0f, false, false, cabeca))
    check(eixos[0].toInt() == 0 && eixos[1].toInt() == 400)
    check(eixos[2].toInt() == m.EIXO_MAX)
    check(eixos[3].toInt() == -m.EIXO_MAX)
    zerar()
    m.aplicar(eixos, 0f, 1f, true, 0f, false, false, cabeca.copyInvert(true))
    check(eixos[3].toInt() == m.EIXO_MAX)
    zerar()
    eixos[2] = 20000
    eixos[3] = -20000
    m.aplicar(eixos, 1f, 1f, true, 0f, false, false, cabeca)
    check(eixos[2].toInt() == m.EIXO_MAX && eixos[3].toInt() == -m.EIXO_MAX)
    zerar()
    m.aplicar(eixos, 1f, 1f, false, 0f, false, false, cabeca)
    check(eixos[2].toInt() == 0 && eixos[3].toInt() == 0)
    println("PASS: head yaw drives right X, look-up is stick-up, the physical stick adds, invalid pose adds nothing")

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
    m.aplicar(eixos, 0f, 0f, false, 1f, false, false, tilt)
    check(eixos[0].toInt() == 0)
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

private fun MapeamentoDeMovimento.Ajuste.copyInvert(y: Boolean) = MapeamentoDeMovimento.Ajuste(
    cabeca, sensCabeca, zonaCabecaRad, yawCheioRad, pitchCheioRad, y,
    inclinacao, sensIncl, zonaInclRad, anguloCheioRad, inverterIncl)
