package org.jellyfin.androidtv.casa

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.tanh

private const val VALOR_PEDIDO = 0.35f
private const val VALOR_ELEGIDO = 0.9f
private const val MITAD_DIAS = 120.0
private const val PREVIOS = 2f
private const val MINIMO_POSITIVAS = 5
private const val EMPUJE = 0.35f
private const val VOTO_MEDIO = 6.8f
private const val PESO_VOTO = 0.04f
private const val INTENSIDAD = 1.3f
private const val MAX_ELENCO = 6

// How much each kind of trait is worth: genre, country, language, cast, creator, decade and type
private val PESOS = mapOf('g' to 0.40f, 'p' to 0.20f, 'i' to 0.12f, 'a' to 0.12f, 'c' to 0.08f, 'd' to 0.05f, 't' to 0.03f)

// Series have their own combined genres, use the ones of the movies to compare both
private val GENEROS_SERIE = mapOf(10759 to listOf(28, 12), 10765 to listOf(878, 14), 10768 to listOf(10752), 10762 to listOf(10751))

/**
 * What a profile did with a title.
 */
@Serializable
data class Huella(
	val clave: String,
	val nombre: String,
	val dia: Long,
	val visto: Float = 0f,
	val gusto: Int = 0,
	val pedido: Boolean = false,
	val elegido: Boolean = false,
	// When it was marked as seen, in seconds. It is not shown in the lists anymore
	val vista: Long = 0L,
	val rasgos: List<String> = emptyList(),
) {
	val valor: Float
		get() = when {
			gusto != 0 -> gusto.toFloat()
			elegido -> maxOf(VALOR_ELEGIDO, visto)
			visto != 0f -> visto
			pedido || vista != 0L -> VALOR_PEDIDO
			else -> 0f
		}
}

/**
 * The traits of a title, taken from a list or from its details.
 */
fun rasgos(datos: JsonObject, tipo: TipoTitulo): List<String> = buildList {
	fun textos(clave: String) = (datos[clave] as? JsonArray).orEmpty().map { it.toString().trim('"') }
	(textos("genreIds").mapNotNull { it.toIntOrNull() } + datos.lista("genres").mapNotNull { it.numero("id") })
		.flatMap { GENEROS_SERIE[it] ?: listOf(it) }
		.forEach { add("g$it") }
	(textos("originCountry").ifEmpty { datos.lista("productionCountries").mapNotNull { it.texto("iso_3166_1") } }).take(2).forEach { add("p$it") }
	datos.texto("originalLanguage")?.let { add("i$it") }
	datos.lista("elenco").take(MAX_ELENCO).mapNotNull { it.texto("nombre") }.forEach { add("a$it") }
	datos.lista("createdBy").mapNotNull { it.texto("name") }.forEach { add("c$it") }
	(datos.texto("firstAirDate") ?: datos.texto("releaseDate"))?.take(3)?.let { add("d$it") }
	add("t${tipo.ruta}")
}.distinct()

/**
 * Compares titles with what was liked before. Nothing leaves the house, it is only a sum of what the liked titles have in common.
 */
class Afinidad(private val huellas: List<Huella>, private val hoy: Long) {
	private fun Huella.vigencia() = 0.5.pow((hoy - dia).coerceAtLeast(0) / MITAD_DIAS).toFloat()

	private val pesos: Map<String, Float> = buildMap<String, Pair<Float, Float>> {
		for (huella in huellas) if (huella.valor != 0f) for (rasgo in huella.rasgos) {
			val (suma, total) = get(rasgo) ?: (0f to 0f)
			put(rasgo, suma + huella.valor * huella.vigencia() to total + huella.vigencia())
		}
	}.mapValues { (_, valor) -> valor.first / (valor.second + PREVIOS) }

	val suficiente = huellas.count { it.valor > 0.3f && it.rasgos.isNotEmpty() } >= MINIMO_POSITIVAS

	/**
	 * The titles that were liked the most, the recent ones first.
	 */
	val preferidos = huellas.filter { it.valor > 0.3f }.sortedByDescending { it.valor * it.vigencia() }

	fun peso(rasgo: String) = pesos[rasgo] ?: 0f

	fun mejores(clase: Char, cantidad: Int) = pesos.entries
		.filter { it.key[0] == clase && it.value > 0.1f }
		.sortedByDescending { it.value }
		.take(cantidad)
		.map { it.key.drop(1) }

	/**
	 * From 1 to 99, where 50 is a title that has nothing to do with what was seen.
	 */
	fun puntaje(rasgos: List<String>, voto: Float? = null, recomendado: Boolean = false): Int {
		var suma = 0f
		for ((clase, propios) in rasgos.groupBy { it[0] }) {
			val valores = propios.map(::peso)
			// Only a few of the actors are known, the others say nothing
			val valor = if (clase == 'a' || clase == 'c') valores.sortedByDescending { abs(it) }.take(2).sum().coerceIn(-1f, 1f) else valores.average().toFloat()
			suma += (PESOS[clase] ?: 0f) * valor
		}
		if (recomendado) suma += EMPUJE
		if (voto != null && voto > 0f) suma += (voto - VOTO_MEDIO) * PESO_VOTO
		return (50 + 50 * tanh(INTENSIDAD * suma)).toInt().coerceIn(1, 99)
	}

	/**
	 * The liked title that has the most in common.
	 */
	fun parecido(clave: String, rasgos: List<String>): Huella? = preferidos
		.filter { it.clave != clave }
		.map { huella -> huella to huella.rasgos.filter { it in rasgos }.sumOf { (PESOS[it[0]] ?: 0f).toDouble() } * huella.valor }
		.filter { (huella, _) -> huella.rasgos.any { it[0] == 'g' && it in rasgos } }
		.maxByOrNull { it.second }
		?.first
}
