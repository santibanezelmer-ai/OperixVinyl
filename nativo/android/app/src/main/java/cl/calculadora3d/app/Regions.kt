// Países y monedas. El país del negocio (identificación tributaria, dirección) es independiente de la moneda en que
// se cotiza: un negocio chileno puede emitir presupuestos en USD. No hay conversión automática de divisas.

package cl.calculadora3d.app

import java.text.Normalizer

data class Country(val code: String, val name: String, val taxIdLabel: String, val currency: String)

/** Catálogo extensible: para agregar un país basta una línea (y su moneda en CURRENCIES si es nueva). */
val COUNTRIES = listOf(
    Country("AR", "Argentina", "CUIT", "ARS"),
    Country("BO", "Bolivia", "NIT", "BOB"),
    Country("BR", "Brasil", "CNPJ / CPF", "BRL"),
    Country("CL", "Chile", "RUT", "CLP"),
    Country("CO", "Colombia", "NIT", "COP"),
    Country("EC", "Ecuador", "RUC", "USD"),
    Country("US", "Estados Unidos", "EIN", "USD"),
    Country("MX", "México", "RFC", "MXN"),
    Country("PY", "Paraguay", "RUC", "PYG"),
    Country("PE", "Perú", "RUC", "PEN"),
    Country("UY", "Uruguay", "RUT", "UYU"),
    Country("VE", "Venezuela", "RIF", "VES"),
)

private val CURRENCY_NAMES = mapOf(
    "CLP" to "Peso chileno", "ARS" to "Peso argentino", "BOB" to "Boliviano", "BRL" to "Real brasileño",
    "COP" to "Peso colombiano", "USD" to "Dólar estadounidense", "PYG" to "Guaraní", "PEN" to "Sol peruano",
    "UYU" to "Peso uruguayo", "VES" to "Bolívar", "MXN" to "Peso mexicano",
)

fun countryOf(code: String?): Country = COUNTRIES.firstOrNull { it.code == code } ?: COUNTRIES.first { it.code == "CL" }

fun currencyName(code: String): String = CURRENCY_NAMES[code] ?: code

/** País sugerido para una moneda (para migrar datos antiguos, donde la moneda definía el país). */
fun countryForCurrency(code: String): String =
    COUNTRIES.firstOrNull { it.name == currencyOf(code).country }?.code ?: COUNTRIES.firstOrNull { it.currency == code }?.code ?: "CL"

/** Países que usan una moneda (para mostrar junto a la moneda en el buscador). */
fun countriesUsing(code: String) = COUNTRIES.filter { it.currency == code }.map { it.name }

private fun fold(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").lowercase().trim()

fun searchCurrencies(query: String): List<Currency> {
    val q = fold(query)
    val all = CURRENCIES.sortedBy { currencyName(it.code) }
    if (q.isEmpty()) return all
    return all.filter { c ->
        listOf(c.code, currencyName(c.code), c.plural, c.country).plus(countriesUsing(c.code)).any { fold(it).contains(q) }
    }
}

fun searchCountries(query: String): List<Country> {
    val q = fold(query)
    return if (q.isEmpty()) COUNTRIES else COUNTRIES.filter { fold(it.name).contains(q) || fold(it.code) == q || fold(it.taxIdLabel).contains(q) }
}
