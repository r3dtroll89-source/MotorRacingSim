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

    val ajuda = MapeamentoDeMovimento.Ajuste(false, 1f, 0f, 1f, 1f, false, true, 1f,
            m.radianos(1.2f), m.radianos(25f), false)
    zerar()
    m.aplicar(eixos, 0f, 0f, false, 0f, true, ajuda)
    check(eixos[0].toInt() == 0 && eixos[1].toInt() == 400)
    zerar()
    eixos[0] = 10000
    m.aplicar(eixos, 0f, 0f, false, 0f, true, ajuda)
    check(eixos[0].toInt() == 10000) { eixos[0] }
    zerar()
    m.aplicar(eixos, 0f, 0f, false, m.radianos(25f), true, ajuda)
    val cheioAjuda = eixos[0].toInt()
    check(cheioAjuda in (0.26f * m.EIXO_MAX).toInt()..(0.30f * m.EIXO_MAX).toInt()) { cheioAjuda }
    check(eixos[1].toInt() == 400)
    zerar()
    eixos[0] = 20000
    m.aplicar(eixos, 0f, 0f, false, m.radianos(25f), true, ajuda)
    check(eixos[0].toInt() > 20000)
    check(eixos[0].toInt() < m.EIXO_MAX)
    zerar()
    eixos[0] = 30000
    m.aplicar(eixos, 0f, 0f, false, m.radianos(25f), true, ajuda)
    check(eixos[0].toInt() == m.EIXO_MAX)
    zerar()
    eixos[0] = 2500
    m.aplicar(eixos, 0f, 0f, false, m.radianos(25f), false, ajuda)
    check(eixos[0].toInt() == 2500)
    println("PASS: tilt adds to the thumbstick, and stays off until the IMU is valid")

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
    val cheio = m.radianos(25f)
    val zona = m.radianos(1.2f)
    val expo = 1.45f
    val forca = 0.28f
    check(abs(m.assistencia(0f, cheio, zona, forca, expo)) < 1e-5f)
    fun em(graus: Float) = abs(m.assistencia(m.radianos(graus), cheio, zona, forca, expo))
    val dois = em(2f)
    val cinco = em(5f)
    val dez = em(10f)
    val quinze = em(15f)
    val vinte = em(20f)
    val vinteCinco = em(25f)
    check(dois < 0.012f) { dois }
    check(cinco > dois && cinco < 0.04f) { cinco }
    check(dez > cinco && dez < 0.10f) { dez }
    check(quinze > dez && quinze < 0.16f) { quinze }
    check(vinte > quinze && vinte < 0.24f) { vinte }
    check(vinteCinco > 0.27f && vinteCinco < 0.29f) { vinteCinco }
    var anterior = 0f
    var grau = 0f
    while(grau <= 30f)
    {
        val agora = em(grau)
        check(agora + 1e-5f >= anterior) { "$grau $anterior -> $agora" }
        anterior = agora
        grau += 0.5f
    }
    val reto = m.curvaPolegar(10000, 1f)
    val meioPolegar = m.curvaPolegar(10000, 1.45f)
    check(abs(reto - 10000f / m.EIXO_MAX) < 1e-4f)
    check(meioPolegar < reto && meioPolegar > 0.15f) { meioPolegar }
    check(abs(m.curvaPolegar(m.EIXO_MAX.toShort(), 1.8f) - 1f) < 1e-3f)
    println("PASS: a small lean adds a little, and a full lean stays under 30 percent")
    println("ASSIST " + listOf(2f, 5f, 10f, 15f, 20f, 25f).joinToString(" ") {
        "${it.toInt()}deg=${"%.1f".format(em(it) * 100f)}%"
    })
    zerar()
    val invertido = MapeamentoDeMovimento.Ajuste(false, 1f, 0f, 1f, 1f, false, true, 1f,
            m.radianos(1.2f), m.radianos(25f), true)
    m.aplicar(eixos, 0f, 0f, false, m.radianos(25f), true, invertido)
    check(eixos[0].toInt() < 0)
    check(eixos[1].toInt() == 400)
    println("PASS: tilt adds the other way when inverted, and left Y stays")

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
    m.aplicar(eixos, 0f, 0f, false, 0f, true, ajuda, 1.5f)
    check(eixos[0].toInt() == 10500) { eixos[0] }
    check(eixos[1].toInt() == 3000) { eixos[1] }
    zerar()
    eixos[0] = 10000
    eixos[1] = 2000
    m.aplicar(eixos, 0f, 0f, false, 0f, true, ajuda, 0.25f)
    check(eixos[0].toInt() == 2500) { eixos[0] }
    check(eixos[1].toInt() == 500) { eixos[1] }
    zerar()
    eixos[0] = 4000
    eixos[1] = -800
    m.aplicar(eixos, 0f, 0f, false, 0f, false, m.DESLIGADO, 0.5f)
    check(eixos[0].toInt() == 2000 && eixos[1].toInt() == -400)
    println("PASS: left-stick gain scales both axes, and a level controller adds nothing")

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
    m.aplicar(eixos, 1f, 1f, true, 1f, true, m.DESLIGADO)
    check(eixos[0].toInt() == 0 && eixos[2].toInt() == 0 && eixos[3].toInt() == 0 && eixos[1].toInt() == 400)
    println("PASS: both modes off leaves the physical sticks alone")


    val estado = MapeamentoDeMovimento.AssistenciaEstado()
    var relogioAjuda = 8_000_000_000L
    estado.atualizar(0f, relogioAjuda, ajuda)
    var aos180 = 0f
    var quadro = 0
    while(quadro < 80)
    {
        relogioAjuda += 4_000_000L
        quadro += 1
        val f = abs(estado.atualizar(m.radianos(25f), relogioAjuda, ajuda))
        if(quadro == 45)
            aos180 = f
    }
    check(aos180 < 0.26f) { aos180 }
    check(abs(estado.fracao()) > 0.27f) { estado.fracao() }
    println("PASS: a snap to full assist is still short at 180 ms and arrives by 320 ms")

    val vol = MapeamentoDeVolante
    check(vol.ALCANCE_PADRAO == 270)
    check(vol.conhecido(vol.VID, vol.PID_NATIVO) && vol.conhecido(vol.VID, vol.PID_PS4) && vol.conhecido(vol.VID, vol.PID_COMPAT))
    check(!vol.conhecido(vol.VID, 1))
    check(vol.g29EmCompat(0x1350) && vol.g29EmCompat(0x1357) && vol.g29EmCompat(0x8900))
    check(!vol.g29EmCompat(0x1200))

    fun u16le(buf: ByteArray, i: Int, v: Int) {
        buf[i] = (v and 0xff).toByte()
        buf[i + 1] = ((v shr 8) and 0xff).toByte()
    }
    val longo = ByteArray(63)
    u16le(longo, 40, 0x8000)
    u16le(longo, 42, 0xffff)
    u16le(longo, 44, 0xffff)
    u16le(longo, 46, 0xffff)
    val centro = vol.interpretar(longo)!!
    check(kotlin.math.abs(centro.volante) < 0.001f) { centro.volante }
    check(centro.acelerador == 0 && centro.freio == 0)
    u16le(longo, 40, 0xffff)
    val direita = vol.interpretar(longo)!!
    check(direita.volante > 0.99f) { direita.volante }
    val comId = ByteArray(64)
    comId[0] = 0x01
    u16le(comId, 41, 0x8000)
    u16le(comId, 43, 0xffff)
    u16le(comId, 45, 0xffff)
    val comIdLido = vol.interpretar(comId)!!
    check(kotlin.math.abs(comIdLido.volante) < 0.001f)

    val curto = ByteArray(8)
    u16le(curto, 4, 0x8000)
    curto[6] = 0xff.toByte()
    curto[7] = 0xff.toByte()
    val curtoLido = vol.interpretar(curto)!!
    check(kotlin.math.abs(curtoLido.volante) < 0.001f)
    check(curtoLido.acelerador == 0 && curtoLido.freio == 0)
    curto[6] = 0
    check(vol.interpretar(curto)!!.acelerador == 255)

    check(vol.pedal16(0) == 255 && vol.pedal16(65535) == 0)
    check(vol.pedal8(255) == 0 && vol.pedal8(0) == 255)

    check(vol.stickX(1f, 270, true).toInt() == m.EIXO_MAX)
    check(vol.stickX(-1f, 270, true).toInt() == -m.EIXO_MAX)
    check(vol.stickX(0.3f, 270, false).toInt() == m.EIXO_MAX)
    check(vol.stickX(0.005f, 270, false).toInt() == 0)
    check(vol.stickX(1f, 900, false).toInt() == m.EIXO_MAX)
    check(vol.stickX(0.5f, 540, false).toInt() > m.EIXO_MAX / 2)

    val parado = vol.mesclar(1000, 40, 50, MapeamentoDeVolante.Leitura(0f, 0, 0, 0), 270, true)
    check(parado.x.toInt() == 1000 && parado.l2 == 40 && parado.r2 == 50)
    check(!parado.volanteAtivo && !parado.freioAtivo && !parado.gasAtivo)
    val virado = vol.mesclar(1000, 40, 50, MapeamentoDeVolante.Leitura(1f, 0, 0, 0), 270, true)
    check(virado.x.toInt() == m.EIXO_MAX && virado.l2 == 40 && virado.r2 == 50 && virado.volanteAtivo)
    val pedais = vol.mesclar(1000, 40, 50, MapeamentoDeVolante.Leitura(0f, 200, 180, 0), 270, true)
    check(pedais.x.toInt() == 1000 && pedais.l2 == 180 && pedais.r2 == 200)
    val quasePedal = vol.mesclar(1000, 40, 50, MapeamentoDeVolante.Leitura(0f, 7, 7, 0), 270, true)
    check(quasePedal.l2 == 40 && quasePedal.r2 == 50)

    val faixa = vol.comandoFaixa(270)
    check(faixa.contentEquals(byteArrayOf(0xf8.toByte(), 0x81.toByte(), 0x0e, 0x01, 0, 0, 0)))
    val mola = vol.comandosMola(vol.MOLA)
    check(mola[0].contentEquals(byteArrayOf(0xfe.toByte(), 0x0d, 0x02, 0x02, 0x30, 0, 0))) { mola[0].joinToString() }
    check(mola[1].contentEquals(byteArrayOf(0x14, 0, 0, 0, 0, 0, 0)))
    val nativo = vol.comandosModoNativo()
    check(nativo[1].contentEquals(byteArrayOf(0xf8.toByte(), 0x09, 0x05, 0x01, 0x01, 0, 0)))
    println("PASS: G29 report, 270 degree range, pedals and DualSense merge")

    val mira = MapeamentoDeMira
    val desvio = FloatArray(2)
    mira.desvioGraus(0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, desvio)
    check(abs(desvio[0]) < 0.05f && abs(desvio[1]) < 0.05f) { "${desvio[0]} ${desvio[1]}" }
    val s45 = 0.70710678f
    mira.desvioGraus(0f, 0f, 0f, 1f, 0f, -s45, 0f, s45, desvio)
    check(abs(desvio[0] - 90f) < 1.5f && abs(desvio[1]) < 1.5f) { "right ${desvio[0]} ${desvio[1]}" }
    mira.desvioGraus(0f, 0f, 0f, 1f, s45, 0f, 0f, s45, desvio)
    check(abs(desvio[1] - 90f) < 1.5f && abs(desvio[0]) < 1.5f) { "up ${desvio[0]} ${desvio[1]}" }
    mira.desvioGraus(0f, -s45, 0f, s45, 0f, -s45, 0f, s45, desvio)
    check(abs(desvio[0]) < 1f && abs(desvio[1]) < 1f) { "same ${desvio[0]}" }
    println("PASS: aim pose yaw is right, pitch is up, and the recenter pose is zero")

    val eixo = FloatArray(2)
    mira.deflexao(0f, 0f, 0f, 0f, 40f, 28f, 1.5f, 1f, false, 0f, eixo)
    check(eixo[0] == 0f && eixo[1] == 0f)
    mira.deflexao(1.4f, 1.4f, 0f, 0f, 40f, 28f, 1.5f, 1f, false, 0f, eixo)
    check(eixo[0] == 0f && eixo[1] == 0f)
    mira.deflexao(40f, 0f, 0f, 0f, 40f, 28f, 0f, 1f, false, 0f, eixo)
    check(abs(eixo[0] - 1f) < 1e-4f) { eixo[0] }
    mira.deflexao(-40f, 0f, 0f, 0f, 40f, 28f, 0f, 1f, false, 0f, eixo)
    check(eixo[0] < -0.99f)
    mira.deflexao(0f, 28f, 0f, 0f, 40f, 28f, 0f, 1f, false, 0f, eixo)
    check(eixo[1] < -0.99f) { eixo[1] }
    mira.deflexao(0f, 28f, 0f, 0f, 40f, 28f, 0f, 1f, true, 0f, eixo)
    check(eixo[1] > 0.99f) { eixo[1] }
    mira.deflexao(20f, 0f, 0f, 0f, 40f, 28f, 0f, 1f, false, 0f, eixo)
    val linear = eixo[0]
    mira.deflexao(20f, 0f, 0f, 0f, 40f, 28f, 0f, 1.4f, false, 0f, eixo)
    check(eixo[0] > 0f && eixo[0] < linear) { "$linear -> ${eixo[0]}" }
    mira.deflexao(0f, 0f, 180f, 0f, 40f, 28f, 0f, 1f, false, 0f, eixo)
    check(eixo[0] == 0f)
    mira.deflexao(0f, 0f, 180f, 0f, 40f, 28f, 0f, 1f, false, 1f, eixo)
    check(eixo[0] > 0.99f) { eixo[0] }
    mira.deflexao(0f, 0f, 5f, 0f, 40f, 28f, 0f, 1f, false, 1f, eixo)
    check(eixo[0] == 0f) { eixo[0] }
    mira.deflexao(80f, -80f, 0f, 0f, 40f, 28f, 0f, 1f, false, 0f, eixo)
    check(abs(eixo[0]) <= 1f && abs(eixo[1]) <= 1f)
    check(mira.gatilho(0.02f) == -1)
    check(mira.gatilho(1f) == 255)
    check(mira.gatilho(0.06f) == -1)
    println("PASS: aim stick has a deadzone, a curve, invert, a flick term and a trigger threshold")

    val paradoMira = mira.mesclar(1000, -400, 50, true, true, 0, 0, -1)
    check(paradoMira.x.toInt() == 1000 && paradoMira.y.toInt() == -400 && paradoMira.r2 == 50)
    check(!paradoMira.mira && !paradoMira.gatilho)
    val fora = mira.mesclar(1000, -400, 50, true, true, mira.paraEixo(0.5f), 0, -1)
    check(fora.x == mira.paraEixo(0.5f) && fora.y.toInt() == 0 && fora.r2 == 50 && fora.mira)
    val soGatilho = mira.mesclar(1000, -400, 50, true, true, 0, 0, 200)
    check(soGatilho.x.toInt() == 1000 && soGatilho.y.toInt() == -400 && soGatilho.r2 == 200 && soGatilho.gatilho)
    val desligada = mira.mesclar(1000, -400, 50, false, true, mira.paraEixo(1f), mira.paraEixo(-1f), 255)
    check(desligada.x.toInt() == 1000 && desligada.y.toInt() == -400 && desligada.r2 == 50)
    val semRastro = mira.mesclar(1000, -400, 50, true, false, mira.paraEixo(1f), 0, 200)
    check(semRastro.x.toInt() == 1000 && semRastro.r2 == 50)
    println("PASS: centered aim and a lost controller pass the DualSense stick and R2 through")

    fun quatDireita(graus: Float): FloatArray {
        val h = -graus * 0.017453292f * 0.5f
        return floatArrayOf(0f, kotlin.math.sin(h), 0f, kotlin.math.cos(h))
    }
    val estadoMira = MapeamentoDeMira.Estado()
    var relogio = 3_000_000_000L
    estadoMira.atualizar(0f, 0f, 0f, 1f, true, 0f, false, relogio, 40f, 28f, 1.5f, 0f, 1f, false, 0f)
    check(estadoMira.eixoX.toInt() == 0 && estadoMira.rastreando)
    val qVinte = quatDireita(20f)
    relogio += 16_000_000L
    estadoMira.atualizar(qVinte[0], qVinte[1], qVinte[2], qVinte[3], true, 0f, false, relogio,
            40f, 28f, 0f, 0f, 1f, false, 0f)
    check(estadoMira.yawGraus > 18f && estadoMira.yawGraus < 22f) { estadoMira.yawGraus }
    check(estadoMira.eixoX > 14000) { estadoMira.eixoX }
    relogio += 16_000_000L
    estadoMira.atualizar(qVinte[0], qVinte[1], qVinte[2], qVinte[3], true, 0.9f, true, relogio,
            40f, 28f, 0f, 0f, 1f, false, 0f)
    check(abs(estadoMira.yawGraus) < 1.5f) { estadoMira.yawGraus }
    check(estadoMira.eixoX.toInt() == 0)
    check(estadoMira.gatilho > 200) { estadoMira.gatilho }
    relogio += 16_000_000L
    estadoMira.atualizar(0f, 0f, 0f, 1f, false, 1f, false, relogio, 40f, 28f, 0f, 0f, 1f, false, 0f)
    check(!estadoMira.rastreando && estadoMira.eixoX.toInt() == 0 && estadoMira.gatilho == -1)
    println("PASS: entering aim recenters, the stick click recenters again, and a lost pose lets go")

    val suave = MapeamentoDeMira.Estado()
    relogio = 4_000_000_000L
    suave.atualizar(0f, 0f, 0f, 1f, true, 0f, false, relogio, 40f, 28f, 0f, 80f, 1f, false, 0f)
    relogio += 8_000_000L
    suave.atualizar(qVinte[0], qVinte[1], qVinte[2], qVinte[3], true, 0f, false, relogio,
            40f, 28f, 0f, 80f, 1f, false, 0f)
    val cedo = suave.eixoX.toInt()
    repeat(60) {
        relogio += 16_000_000L
        suave.atualizar(qVinte[0], qVinte[1], qVinte[2], qVinte[3], true, 0f, false, relogio,
                40f, 28f, 0f, 80f, 1f, false, 0f)
    }
    check(cedo < suave.eixoX) { "$cedo -> ${suave.eixoX}" }
    check(suave.eixoX > 12000) { suave.eixoX }
    println("PASS: aim smoothing lags a step and then settles on the held pose")

}

@Suppress("unused")
private fun MapeamentoDeMovimento.Ajuste.copyInvert(y: Boolean) = MapeamentoDeMovimento.Ajuste(
    cabeca, sensCabeca, zonaCabecaRad, yawCheioRad, pitchCheioRad, y,
    inclinacao, sensIncl, zonaInclRad, anguloCheioRad, inverterIncl)
