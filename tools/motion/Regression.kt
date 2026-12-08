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
    val zero = abs(m.respostaOlhar(0f, 0.70f, 0.017f, 1.15f, 0.62f, 1f, 0.22f))
    check(zero == 0f) { zero }
    // 6 degrees on a 40 degree range must clear a typical game deadzone (~15-20%).
    val seis = abs(m.respostaOlhar(0.105f, 0.70f, 0.017f, 1.15f, 0.62f, 1f, 0.22f))
    check(seis >= 0.18f) { seis }
    val dezoito = abs(m.respostaOlhar(0.314f, 0.70f, 0.017f, 1.15f, 0.62f, 1f, 0.22f))
    check(dezoito > seis && dezoito < 0.55f) { "$seis -> $dezoito" }
    val topo = abs(m.respostaOlhar(0.70f, 0.70f, 0.017f, 1.15f, 0.62f, 1f, 0.22f))
    check(topo <= 0.63f && topo >= 0.55f) { topo }
    val diretoCheio = abs(m.respostaOlhar(1f, 1f, 0f, 1f, 1f, 1f, 0f))
    check(diretoCheio > 0.98f) { diretoCheio }
    println("PASS: a small look clears a game deadzone, and a full look stays calmer than a full stick")

    val macio = MapeamentoDeMovimento.Ajuste(true, 1f, 0.017f, 0.70f, 0.45f, false, false, 1f, 0f, 1f, false,
            1.15f, 0.62f, 400f, 0f, 0f, 0.22f)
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
    val cheio = m.radianos(32f)
    val zona = m.radianos(0.8f)
    val expo = 1.9f
    check(abs(m.respostaInclinacao(0f, cheio, zona, 1f, expo)) < 1e-5f)
    fun em(graus: Float) = abs(m.respostaInclinacao(m.radianos(graus), cheio, zona, 1f, expo))
    val um = em(1f)
    val tres = em(3f)
    val cincoG = em(5f)
    val dez = em(10f)
    val vinte = em(20f)
    val trinta = em(30f)
    val cheioTilt = em(32f)
    check(um < 0.03f) { um }
    check(tres > um && tres < 0.04f) { tres }
    check(cincoG > tres && cincoG < 0.08f) { cincoG }
    check(dez > cincoG && dez < 0.20f) { dez }
    check(vinte > dez && vinte < 0.55f) { vinte }
    check(trinta > vinte && trinta < 0.98f) { trinta }
    check(cheioTilt > 0.98f) { cheioTilt }
    var anterior = 0f
    var maiorSalto = 0f
    var grau = 0f
    while(grau <= 35f)
    {
        val agora = em(grau)
        check(agora + 1e-5f >= anterior) { "$grau $anterior -> $agora" }
        maiorSalto = maxOf(maiorSalto, agora - anterior)
        anterior = agora
        grau += 0.5f
    }
    check(maiorSalto < 0.08f) { maiorSalto }
    val reto = abs(m.respostaInclinacao(m.radianos(1f), cheio, 0f, 1f, expo))
    val linear = abs(m.respostaInclinacao(m.radianos(10f), cheio, zona, 1f, 1f))
    val gentil = abs(m.respostaInclinacao(m.radianos(10f), cheio, zona, 1f, 1.9f))
    val mais = abs(m.respostaInclinacao(m.radianos(10f), cheio, zona, 1f, 2.5f))
    check(reto < 0.08f) { reto }
    check(linear > gentil && gentil > mais) { "$linear $gentil $mais" }
    val cedo = abs(m.respostaInclinacao(m.radianos(20f), cheio, zona, 1.6f, expo))
    check(cedo > vinte) { "$cedo vs $vinte" }
    println("PASS: lean rises from zero, stays flat at the start, and fills near 32 degrees")
    println("TABLE " + listOf(1f, 3f, 5f, 10f, 20f, 30f).joinToString(" ") {
        "${it.toInt()}deg=${"%.1f".format(em(it) * 100f)}%"
    })
    zerar()
    val invertido = MapeamentoDeMovimento.Ajuste(false, 1f, 0f, 1f, 1f, false, true, 1f, 0f, 1f, true)
    m.aplicar(eixos, 0f, 0f, false, 1f, true, false, invertido)
    check(eixos[0].toInt() == -m.EIXO_MAX)
    println("PASS: tilt replaces left X, the stick overrides with hysteresis, left Y stays")

    check(m.escalarEixo(1000, 1f).toInt() == 1000)
    check(m.escalarEixo(-400, 1f).toInt() == -400)
    check(m.escalarEixo(1000, 0.5f).toInt() == 500)
    check(m.escalarEixo(-1000, 1.5f).toInt() == -1500)
    check(m.escalarEixo(40, 0.25f).toInt() == 10)
    check(m.escalarEixo(30000, 1.5f).toInt() == m.EIXO_MAX)
    check(m.escalarEixo(-30000, 1.5f).toInt() == -m.EIXO_MAX)
    zerar()
    eixos[0] = 7000
    eixos[1] = 2000
    m.aplicar(eixos, 0f, 0f, false, 1f, true, false, tilt, 1.5f)
    check(eixos[0].toInt() == m.EIXO_MAX) { eixos[0] }
    check(eixos[1].toInt() == 3000) { eixos[1] }
    zerar()
    eixos[0] = 10000
    eixos[1] = 2000
    m.aplicar(eixos, 0f, 0f, false, 1f, true, false, tilt, 0.25f)
    check(eixos[0].toInt() == 2500) { eixos[0] }
    check(eixos[1].toInt() == 500) { eixos[1] }
    zerar()
    eixos[0] = 4000
    eixos[1] = -800
    m.aplicar(eixos, 0f, 0f, false, 0f, false, false, m.DESLIGADO, 0.5f)
    check(eixos[0].toInt() == 2000 && eixos[1].toInt() == -400)
    println("PASS: left-stick gain scales both axes, clamps, and does not move the tilt takeover")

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

    check(abs(m.cheioManoplaRad(32f, 32f) - m.radianos(45f)) < 1e-4f)
    check(abs(m.zonaManoplaRad(0.8f, 0.8f) - m.radianos(1f)) < 1e-5f)
    check(m.zonaManoplaRad(0f, 0.8f) == 0f)
    check(abs(m.corteManopla(1) - 2f) < 1e-4f)
    check(m.corteManopla(0) > m.corteManopla(1))
    check(m.corteManopla(3) < m.corteManopla(1))
    val cheioM = m.radianos(45f)
    val zonaM = m.radianos(1f)
    fun barra(graus: Float) = abs(m.respostaInclinacao(m.radianos(graus), cheioM, zonaM, 1f, 1.2f))
    val em2 = barra(2f)
    val em5 = barra(5f)
    val em10 = barra(10f)
    val em20 = barra(20f)
    val em30 = barra(30f)
    val em45 = barra(45f)
    check(em2 in 0.012f..0.030f) { em2 }
    check(em5 in 0.05f..0.09f) { em5 }
    check(em10 in 0.13f..0.19f) { em10 }
    check(em20 in 0.32f..0.43f) { em20 }
    check(em30 in 0.55f..0.70f) { em30 }
    check(em45 > 0.98f) { em45 }
    check(em30 < 0.75f) { em30 }
    check(em20 < em30 && em30 < em45)
    var anteriorM = 0f
    var saltoM = 0f
    var grauM = 0f
    while(grauM <= 45f)
    {
        val agoraM = barra(grauM)
        check(agoraM + 1e-5f >= anteriorM) { "$grauM $anteriorM -> $agoraM" }
        saltoM = maxOf(saltoM, agoraM - anteriorM)
        anteriorM = agoraM
        grauM += 0.5f
    }
    check(saltoM < 0.04f) { saltoM }
    println("PASS: handlebar rises almost with the lean and is still short of full at 30 degrees")
    println("TABLE " + listOf(2f, 5f, 10f, 20f, 30f, 45f).joinToString(" ") {
        "${it.toInt()}deg=${"%.1f".format(barra(it) * 100f)}%"
    })

    val manopla = MapeamentoDeMovimento.Ajuste(
            false, 1f, 0f, 1f, 1f, false, true, 1f, zonaM, cheioM, false,
            1.15f, 0.62f, 1800f, 70f, 0f, 0.22f, 1.2f,
            true, 2f, 0.5f, 1f, 1000f / 280f, m.radianos(0.6f), 0.08f)
    val est = MapeamentoDeMovimento.InclinacaoEstado()
    var relogio = 5_000_000_000L
    est.atualizar(0f, relogio, manopla)
    var msCheio = -1
    var aos240 = 0f
    var quadro = 0
    while(quadro < 120)
    {
        relogio += 4_000_000L
        quadro += 1
        val f = abs(est.atualizar(cheioM, relogio, manopla))
        if(quadro == 60)
            aos240 = f
        if(msCheio < 0 && f > 0.98f)
            msCheio = quadro * 4
    }
    check(aos240 < 0.92f) { aos240 }
    check(msCheio in 260..320) { msCheio }
    println("PASS: a snap to full lock is still short at 240 ms and arrives around $msCheio ms")

    val miudo = MapeamentoDeMovimento.InclinacaoEstado()
    relogio = 6_000_000_000L
    miudo.atualizar(0f, relogio, manopla)
    repeat(40) {
        relogio += 4_000_000L
        miudo.atualizar(m.radianos(5f), relogio, manopla)
    }
    check(abs(miudo.fracao()) > 0.04f) { miudo.fracao() }
    println("PASS: a small lean is not held back for the full-lock time")

    val firme = MapeamentoDeMovimento.InclinacaoEstado()
    relogio = 7_000_000_000L
    firme.atualizar(0f, relogio, manopla)
    val quinze = m.radianos(15f)
    repeat(120) {
        relogio += 4_000_000L
        firme.atualizar(quinze, relogio, manopla)
    }
    val parado = firme.fracao()
    var tremor = 0f
    var sinalT = 1f
    repeat(50) {
        relogio += 4_000_000L
        val f = firme.atualizar(m.radianos(15f + 0.4f * sinalT), relogio, manopla)
        sinalT = -sinalT
        tremor = maxOf(tremor, abs(f - parado))
    }
    check(tremor < 0.01f) { tremor }
    repeat(100) {
        relogio += 4_000_000L
        firme.atualizar(m.radianos(20f), relogio, manopla)
    }
    check(firme.fracao() > parado + 0.05f) { "${firme.fracao()} vs $parado" }
    println("PASS: tremor inside the play does not move a held lean, and a real lean does")

    val direita = m.taxaGuinada(0f, 0f, -1f, 0f, 0f, 1f)
    val esquerda = m.taxaGuinada(0f, 0f, 1f, 0f, 0f, 1f)
    val rolou = m.taxaGuinada(1f, 0f, 0f, 0f, 0f, 1f)
    check(direita > 0.9f) { direita }
    check(esquerda < -0.9f) { esquerda }
    check(abs(rolou) < 1e-5f) { rolou }
    val inclinado = m.taxaGuinada(0f, -0.6f, -0.8f, 0f, 0.6f, 0.8f)
    check(inclinado > 0.9f) { inclinado }
    println("PASS: yaw is rotation around gravity, and a lean does not yaw")

    val cheioR = m.radianos(32f)
    val zonaR = m.radianos(1f)
    fun giro(graus: Float) = abs(m.respostaInclinacao(m.radianos(graus), cheioR, zonaR, 1f, 1.2f))
    val g2 = giro(2f)
    val g5 = giro(5f)
    val g10 = giro(10f)
    val g20 = giro(20f)
    val g30 = giro(30f)
    check(g2 in 0.02f..0.06f) { g2 }
    check(g5 in 0.08f..0.16f) { g5 }
    check(g10 in 0.20f..0.32f) { g10 }
    check(g20 in 0.50f..0.68f) { g20 }
    check(g30 in 0.85f..0.98f) { g30 }
    check(giro(32f) > 0.98f)
    check(g2 < g5 && g5 < g10 && g10 < g20 && g20 < g30)
    println("PASS: a wrist twist fills near 32 degrees and still has room at 20")
    println("ROTATION " + listOf(2f, 5f, 10f, 20f, 30f).joinToString(" ") {
        "${it.toInt()}deg=${"%.1f".format(giro(it) * 100f)}%"
    })

    val gEstado = MapeamentoDeMovimento.GuinadaEstado()
    val teto = m.radianos(32f)
    fun marchar(estado: MapeamentoDeMovimento.GuinadaEstado, taxa: Float, modulo: Float, segundos: Float, limite: Float = teto) {
        var falta = segundos
        while(falta > 1e-6f) {
            val d = if(falta > 0.004f) 0.004f else falta
            estado.atualizar(taxa, modulo, d, limite)
            falta -= d
        }
    }
    marchar(gEstado, 0.03f, 0.01f, 1.2f)
    check(gEstado.biasPronto)
    check(abs(gEstado.bias - 0.03f) < 0.008f) { gEstado.bias }
    check(abs(gEstado.angulo) < 0.03f) { gEstado.angulo }
    println("PASS: a still controller calibrates gyro bias and does not walk the wheel")

    gEstado.reiniciar()
    marchar(gEstado, 2f, 2f, 0.1745f)
    val vinteGraus = gEstado.angulo
    check(abs(vinteGraus - m.radianos(20f)) < 0.03f) { vinteGraus }
    marchar(gEstado, 0.03f, 0.01f, 2f)
    check(abs(gEstado.angulo - vinteGraus) < 0.02f) { gEstado.angulo }
    println("PASS: a held turn stays put while the controller is still")

    gEstado.reiniciar()
    marchar(gEstado, 1f, 1f, 0.0524f)
    val perto = gEstado.angulo
    check(perto > m.radianos(2f) && perto < m.radianos(4.5f)) { perto }
    marchar(gEstado, 0.03f, 0.01f, 8f)
    check(abs(gEstado.angulo) < abs(perto) * 0.55f) { gEstado.angulo }
    println("PASS: drift near center leaks back, and only near center")

    gEstado.reiniciar()
    marchar(gEstado, 3f, 3f, 1f)
    check(abs(gEstado.angulo - teto) < 1e-4f) { gEstado.angulo }
    marchar(gEstado, -3f, 3f, 0.05f)
    check(gEstado.angulo < teto - 0.1f) { gEstado.angulo }
    println("PASS: twisting past full lock does not hide extra angle")
}

@Suppress("unused")
private fun MapeamentoDeMovimento.Ajuste.copyInvert(y: Boolean) = MapeamentoDeMovimento.Ajuste(
    cabeca, sensCabeca, zonaCabecaRad, yawCheioRad, pitchCheioRad, y,
    inclinacao, sensIncl, zonaInclRad, anguloCheioRad, inverterIncl)
