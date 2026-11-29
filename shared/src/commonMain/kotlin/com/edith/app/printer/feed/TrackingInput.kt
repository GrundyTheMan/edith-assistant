package com.edith.app.printer.feed

import kotlin.math.roundToLong

/**
 * What the owner types on the Maintenance card's editor, checked the way Jarvis checks it (`cleanTracking` in its `printerTracking.ts`: a number must be above 0 and at most
 * its limit), so a wrong value is told at once. Jarvis checks again and refuses anything it would drop, with its reason.
 */
object TrackingInput {
    const val MAX_ROLL_PRICE = 10_000.0
    const val MAX_ROLL_GRAMS = 20_000.0
    const val MAX_WATTS = 5_000.0
    const val MAX_KWH_PRICE = 100.0
    const val MAX_HOURS = 10_000.0
    const val MAX_CURRENCY = 4

    /** The editor's fields as text. A blank price field means "not set". */
    data class CostsForm(val rollPrice: String = "", val rollGrams: String = "", val watts: String = "", val kwhPrice: String = "", val currency: String = "")

    sealed interface Parsed<out T> {
        data class Ok<T>(val value: T) : Parsed<T>
        data class Problem(val words: String) : Parsed<Nothing>
    }

    /** The form as text again, from what Jarvis kept. */
    fun form(costs: PrinterCosts?): CostsForm = CostsForm(
        costs?.rollPrice?.let(::show).orEmpty(), costs?.rollGrams?.let(::show).orEmpty(), costs?.watts?.let(::show).orEmpty(),
        costs?.kwhPrice?.let(::show).orEmpty(), costs?.currency.orEmpty(),
    )

    fun costs(f: CostsForm): Parsed<PrinterCosts> {
        val price = number(f.rollPrice, "Roll price", MAX_ROLL_PRICE)
        val grams = number(f.rollGrams, "Roll weight", MAX_ROLL_GRAMS)
        val watts = number(f.watts, "Power", MAX_WATTS)
        val kwh = number(f.kwhPrice, "Electricity price", MAX_KWH_PRICE)
        listOf(price, grams, watts, kwh).filterIsInstance<Parsed.Problem>().firstOrNull()?.let { return it }
        val currency = f.currency.trim()
        if (currency.length > MAX_CURRENCY) return Parsed.Problem("The currency sign can be at most $MAX_CURRENCY characters.")
        return Parsed.Ok(
            PrinterCosts(
                rollPrice = (price as Parsed.Ok).value, rollGrams = (grams as Parsed.Ok).value, watts = (watts as Parsed.Ok).value,
                kwhPrice = (kwh as Parsed.Ok).value, currency = currency.ifEmpty { null },
            ),
        )
    }

    /** Print hours between two upkeeps: a whole number from 1 up. Blank is a problem (to go back to the default, leave the job's interval alone). */
    fun hours(text: String, label: String): Parsed<Double> {
        val n = text.trim().replace(',', '.').toDoubleOrNull()
        return when {
            n == null -> Parsed.Problem("$label: type the number of print hours.")
            n < 1 || n > MAX_HOURS -> Parsed.Problem("$label: use 1 to ${MAX_HOURS.toLong()} print hours.")
            else -> Parsed.Ok(n.roundToLong().toDouble())
        }
    }

    private fun number(text: String, label: String, max: Double): Parsed<Double?> {
        val t = text.trim()
        if (t.isEmpty()) return Parsed.Ok(null)
        val n = t.replace(',', '.').toDoubleOrNull() ?: return Parsed.Problem("$label: type a number.")
        if (n <= 0 || n > max) return Parsed.Problem("$label: use a number above 0 and up to ${show(max)}.")
        return Parsed.Ok(n)
    }

    private fun show(v: Double): String = if (v == v.toLong().toDouble()) v.toLong().toString() else v.toString()

    /** A price the owner set, always with two decimals ("€24.50"); amounts a print cost use [money]. */
    fun price(amount: Double, currency: String?): String {
        val sign = currency?.takeIf { it.isNotBlank() } ?: "$"
        val cents = (amount * 100).roundToLong()
        return sign + group(cents / 100) + "." + (cents % 100).toString().padStart(2, '0')
    }

    private fun group(n: Long): String = n.toString().reversed().chunked(3).joinToString(",").reversed()

    /** An amount as the page shows it: two decimals under 10, whole numbers above, with [currency] (default "$") in front. */
    fun money(amount: Double, currency: String?): String {
        val sign = currency?.takeIf { it.isNotBlank() } ?: "$"
        if (amount >= 10) return sign + group(amount.roundToLong())
        val cents = (amount * 100).roundToLong()
        return sign + (cents / 100).toString() + "." + (cents % 100).toString().padStart(2, '0')
    }
}
