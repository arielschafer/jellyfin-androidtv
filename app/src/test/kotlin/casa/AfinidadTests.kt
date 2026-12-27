package org.jellyfin.androidtv.casa

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.comparables.shouldBeGreaterThan
import io.kotest.matchers.comparables.shouldBeLessThan
import io.kotest.matchers.shouldBe
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

class AfinidadTests : FunSpec({
	val drama = listOf("g18", "pES", "ies", "d202", "ttv")
	val ciencia = listOf("g878", "pUS", "ien", "d201", "tmovie")
	fun huella(numero: Int, rasgos: List<String>, valor: Float, dia: Long = 1000) = Huella("tv:$numero", "T$numero", dia, visto = valor, rasgos = rasgos)

	test("needs some liked titles") {
		Afinidad((1..4).map { huella(it, drama, 0.8f) }, 1000).suficiente shouldBe false
		Afinidad((1..5).map { huella(it, drama, 0.8f) }, 1000).suficiente shouldBe true
	}

	test("prefers what is similar to the liked titles") {
		val afinidad = Afinidad((1..6).map { huella(it, drama, 0.9f) } + (7..9).map { huella(it, ciencia, -1f) }, 1000)
		afinidad.puntaje(drama) shouldBeGreaterThan 70
		afinidad.puntaje(ciencia) shouldBeLessThan 45
		afinidad.puntaje(listOf("g99")) shouldBe 50
		afinidad.puntaje(drama, recomendado = true) shouldBeGreaterThan afinidad.puntaje(drama)
		afinidad.mejores('p', 2) shouldBe listOf("ES")
		afinidad.parecido("tv:99", drama)?.rasgos shouldBe drama
	}

	test("recent titles are more important") {
		val afinidad = Afinidad((1..5).map { huella(it, drama, 0.9f, dia = 200) } + (6..10).map { huella(it, ciencia, 0.9f, dia = 1000) }, 1000)
		afinidad.puntaje(ciencia) shouldBeGreaterThan afinidad.puntaje(drama)
		afinidad.preferidos.first().rasgos shouldBe ciencia
	}

	test("reads the traits of lists and details") {
		val lista = Json.parseToJsonElement("""{"genreIds":[10765,18],"originCountry":["ES"],"originalLanguage":"es","firstAirDate":"2021-02-03"}""").jsonObject
		rasgos(lista, TipoTitulo.SERIE) shouldBe listOf("g878", "g14", "g18", "pES", "ies", "d202", "ttv")
		val detalle = Json.parseToJsonElement("""{"genres":[{"id":18,"name":"Drama"}],"productionCountries":[{"iso_3166_1":"US"}],"elenco":[{"nombre":"Ana"}],"releaseDate":"1999-01-01"}""").jsonObject
		rasgos(detalle, TipoTitulo.PELICULA) shouldBe listOf("g18", "pUS", "aAna", "d199", "tmovie")
	}
})
