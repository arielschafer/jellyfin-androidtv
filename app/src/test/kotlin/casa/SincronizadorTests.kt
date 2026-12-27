package org.jellyfin.androidtv.casa

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.ints.shouldBeInRange
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import kotlin.random.Random

class SincronizadorTests : FunSpec({
	fun dialogo(semilla: Int, cantidad: Int = 900): List<LineaSubtitulo> {
		val azar = Random(semilla)
		var momento = 40_000
		return List(cantidad) {
			momento += azar.nextInt(200, 9_000)
			val fin = momento + azar.nextInt(900, 4_500)
			LineaSubtitulo(momento, fin, "Línea $it").also { momento = fin }
		}
	}

	// Another translation: some lines are joined or missing and the times are a bit different
	fun traduccion(lineas: List<LineaSubtitulo>, desfase: Int, velocidad: Double): List<LineaSubtitulo> {
		val azar = Random(5)
		return lineas.filter { azar.nextInt(10) > 0 }.map {
			LineaSubtitulo(((it.inicio + azar.nextInt(-150, 150) - desfase) / velocidad).toInt().coerceAtLeast(0), ((it.fin + azar.nextInt(-300, 300) - desfase) / velocidad).toInt().coerceAtLeast(1), it.texto)
		}
	}

	test("finds the offset of another version") {
		for (desfase in listOf(-23_400, 0, 1_250, 61_000)) {
			val referencia = dialogo(1).filter { it.inicio > 65_000 }
			val ajuste = Sincronizador.calcular(referencia, traduccion(referencia, desfase, 1.0)).shouldNotBeNull()
			ajuste.velocidad shouldBe 1.0
			ajuste.desfase shouldBeInRange desfase - 120..desfase + 120
		}
	}

	test("finds another speed") {
		val referencia = dialogo(2)
		val ajuste = Sincronizador.calcular(referencia, traduccion(referencia, 2_000, 25 / 23.976)).shouldNotBeNull()
		ajuste.velocidad shouldBe 25 / 23.976
		ajuste.desfase shouldBeInRange 1_800..2_200
	}

	test("rejects another video") {
		Sincronizador.calcular(dialogo(3), dialogo(4)) shouldBe null
	}

	test("reads and writes") {
		val lineas = Sincronizador.leer("1\r\n00:00:01,500 --> 00:00:03,020\r\nHola\r\n¿qué tal?\r\n\r\n2\r\n01:02:03,004 --> 01:02:05,000\r\n<i>Bien</i>\r\n")
		lineas.map { it.inicio } shouldBe listOf(1_500, 3_723_004)
		lineas.first().texto shouldBe "Hola\n¿qué tal?"
		Sincronizador.leer(Sincronizador.escribir(lineas)).map { it.fin } shouldBe lineas.map { it.fin }
	}
})
