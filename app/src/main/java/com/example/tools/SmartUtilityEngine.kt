package com.example.tools

import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sqrt

data class SmartRoutineInfo(
    val id: String,
    val title: String,
    val subtitle: String,
    val badge: String
)

data class SmartCalcResult(
    val success: Boolean,
    val formattedResult: String,
    val numericValue: Double? = null,
    val message: String
)

object SmartUtilityEngine {

    val smartRoutines: List<SmartRoutineInfo> = listOf(
        SmartRoutineInfo(
            id = "MORNING_BRIEFING",
            title = "Morning Briefing",
            subtitle = "Date, battery, network, pending tasks, reminders & alarms",
            badge = "Digest"
        ),
        SmartRoutineInfo(
            id = "FOCUS_MODE",
            title = "Deep Focus (25m)",
            subtitle = "Enable DND, soften media audio & launch 25-min Pomodoro timer",
            badge = "25m Timer"
        ),
        SmartRoutineInfo(
            id = "SLEEP_NIGHT_MODE",
            title = "Night & Sleep Mode",
            subtitle = "Enable Do Not Disturb, dim screen & check upcoming alarms",
            badge = "Night"
        ),
        SmartRoutineInfo(
            id = "BATTERY_SAVER_ROUTINE",
            title = "Battery Saver Prep",
            subtitle = "Reduce brightness, lower media volume & inspect power draw",
            badge = "Power"
        ),
        SmartRoutineInfo(
            id = "DRIVING_PREP",
            title = "Commute & Driving Prep",
            subtitle = "Boost media audio & check Bluetooth and GPS readiness",
            badge = "Drive"
        )
    )

    fun calculateOrConvert(expression: String): SmartCalcResult {
        val raw = normalizeDigits(expression).trim()
        if (raw.isBlank()) {
            return SmartCalcResult(
                success = false,
                formattedResult = "",
                message = "Provide a math expression or unit conversion (for example: '18% of 2450' or '100 F to C')."
            )
        }

        // Check percentage phrases like "18% of 2450"
        val pctOfMatch = Regex(
            """^\s*([+-]?\d+(?:\.\d+)?)\s*%\s+of\s+([+-]?\d+(?:\.\d+)?)\s*$""",
            RegexOption.IGNORE_CASE
        ).matchEntire(raw)
        if (pctOfMatch != null) {
            val pct = pctOfMatch.groupValues[1].toDoubleOrNull()
            val base = pctOfMatch.groupValues[2].toDoubleOrNull()
            if (pct != null && base != null) {
                val res = (pct / 100.0) * base
                val formatted = formatNumber(res)
                return SmartCalcResult(
                    success = true,
                    formattedResult = formatted,
                    numericValue = res,
                    message = "${pctOfMatch.groupValues[1]}% of ${pctOfMatch.groupValues[2]} = $formatted"
                )
            }
        }

        // Check unit conversion: "<value> <fromUnit> to/in <toUnit>"
        val convMatch = Regex(
            """^\s*([+-]?\d+(?:\.\d+)?)\s*([a-zA-Z°/]+(?:\s+(?!to\b|in\b|into\b)[a-zA-Z]+)?)\s+(?:to|in|into)\s+([a-zA-Z°/]+(?:\s+[a-zA-Z]+)?)\s*$""",
            RegexOption.IGNORE_CASE
        ).matchEntire(raw)
        if (convMatch != null) {
            val value = convMatch.groupValues[1].toDoubleOrNull()
            val fromUnit = convMatch.groupValues[2]
            val toUnit = convMatch.groupValues[3]
            if (value != null) {
                val converted = convertUnit(value, fromUnit, toUnit)
                if (converted != null) return converted
            }
        }

        return try {
            val sanitized = raw
                .replace("×", "*")
                .replace("÷", "/")
                .replace("−", "-")
                .replace(",", "")
                .replace(Regex("""(\d+(?:\.\d+)?)\s*%""")) { "(${it.groupValues[1]}/100.0)" }
            val result = ExpressionParser(sanitized).parse()
            if (result.isNaN() || result.isInfinite()) {
                SmartCalcResult(false, "", message = "Expression resulted in an undefined number.")
            } else {
                val formatted = formatNumber(result)
                SmartCalcResult(
                    success = true,
                    formattedResult = formatted,
                    numericValue = result,
                    message = "$raw = $formatted"
                )
            }
        } catch (e: Exception) {
            SmartCalcResult(
                success = false,
                formattedResult = "",
                message = "Could not evaluate '$expression': ${e.message ?: "invalid syntax"}"
            )
        }
    }

    private fun convertUnit(value: Double, fromRaw: String, toRaw: String): SmartCalcResult? {
        val from = normalizeUnit(fromRaw)
        val to = normalizeUnit(toRaw)
        if (from == null || to == null) return null

        // Temperature
        if (from in setOf("c", "f", "k") && to in setOf("c", "f", "k")) {
            val celsius = when (from) {
                "c" -> value
                "f" -> (value - 32.0) * 5.0 / 9.0
                "k" -> value - 273.15
                else -> value
            }
            val target = when (to) {
                "c" -> celsius
                "f" -> (celsius * 9.0 / 5.0) + 32.0
                "k" -> celsius + 273.15
                else -> celsius
            }
            val formatted = "${formatNumber(target)} °${to.uppercase(Locale.US)}"
            return SmartCalcResult(
                success = true,
                formattedResult = formatted,
                numericValue = target,
                message = "${formatNumber(value)} °${from.uppercase(Locale.US)} = $formatted"
            )
        }

        val categoryAndFactors: List<Map<String, Double>> = listOf(
            // Length -> base meters
            mapOf(
                "mm" to 0.001,
                "cm" to 0.01,
                "m" to 1.0,
                "km" to 1000.0,
                "in" to 0.0254,
                "ft" to 0.3048,
                "yd" to 0.9144,
                "mi" to 1609.344
            ),
            // Mass -> base grams
            mapOf(
                "mg" to 0.001,
                "g" to 1.0,
                "kg" to 1000.0,
                "oz" to 28.349523125,
                "lb" to 453.59237
            ),
            // Data -> base bytes
            mapOf(
                "b" to 1.0,
                "kb" to 1024.0,
                "mb" to 1024.0 * 1024.0,
                "gb" to 1024.0 * 1024.0 * 1024.0,
                "tb" to 1024.0 * 1024.0 * 1024.0 * 1024.0
            ),
            // Speed -> base m/s
            mapOf(
                "mps" to 1.0,
                "kmh" to (1.0 / 3.6),
                "mph" to 0.44704
            ),
            // Time -> base seconds
            mapOf(
                "sec" to 1.0,
                "min" to 60.0,
                "hr" to 3600.0,
                "day" to 86400.0
            ),
            // Area -> base square meters
            mapOf(
                "sqm" to 1.0,
                "sqft" to 0.09290304,
                "sqkm" to 1_000_000.0,
                "acre" to 4046.8564224,
                "hectare" to 10_000.0,
                "decimal" to 40.468564224,
                "katha" to 66.8901888,
                "bigha" to 1337.803776
            )
        )

        val table = categoryAndFactors.firstOrNull { from in it && to in it } ?: return null
        val baseValue = value * (table[from] ?: return null)
        val target = baseValue / (table[to] ?: return null)
        val formatted = "${formatNumber(target)} $to"
        return SmartCalcResult(
            success = true,
            formattedResult = formatted,
            numericValue = target,
            message = "${formatNumber(value)} $from = $formatted"
        )
    }

    private fun normalizeUnit(raw: String): String? = when (raw.trim().replace(Regex("\\s+"), " ").lowercase(Locale.US)) {
        "c", "°c", "celsius", "centigrade" -> "c"
        "f", "°f", "fahrenheit" -> "f"
        "k", "kelvin" -> "k"
        "mm", "millimeter", "millimeters" -> "mm"
        "cm", "centimeter", "centimeters" -> "cm"
        "m", "meter", "meters" -> "m"
        "km", "kilometer", "kilometers" -> "km"
        "in", "inch", "inches" -> "in"
        "ft", "foot", "feet" -> "ft"
        "yd", "yard", "yards" -> "yd"
        "mi", "mile", "miles" -> "mi"
        "mg", "milligram", "milligrams" -> "mg"
        "g", "gram", "grams" -> "g"
        "kg", "kilogram", "kilograms" -> "kg"
        "oz", "ounce", "ounces" -> "oz"
        "lb", "lbs", "pound", "pounds" -> "lb"
        "b", "byte", "bytes" -> "b"
        "kb", "kilobyte", "kilobytes" -> "kb"
        "mb", "megabyte", "megabytes" -> "mb"
        "gb", "gigabyte", "gigabytes" -> "gb"
        "tb", "terabyte", "terabytes" -> "tb"
        "m/s", "mps" -> "mps"
        "km/h", "kmh", "kph" -> "kmh"
        "mph" -> "mph"
        "s", "sec", "second", "seconds" -> "sec"
        "min", "mins", "minute", "minutes" -> "min"
        "h", "hr", "hrs", "hour", "hours" -> "hr"
        "d", "day", "days" -> "day"
        "sqm", "sq m", "sq_m", "square meter", "square meters" -> "sqm"
        "sqft", "sq ft", "sq_ft", "square foot", "square feet", "sft" -> "sqft"
        "sqkm", "sq km", "sq_km", "square kilometer", "square kilometers" -> "sqkm"
        "acre", "acres" -> "acre"
        "ha", "hectare", "hectares" -> "hectare"
        "decimal", "decimals", "shotok", "shatak", "satak" -> "decimal"
        "katha", "kathas" -> "katha"
        "bigha", "bighas" -> "bigha"
        else -> null
    }

    private fun formatNumber(value: Double): String {
        val bd = BigDecimal.valueOf(value).setScale(6, RoundingMode.HALF_UP).stripTrailingZeros()
        return bd.toPlainString()
    }

    fun normalizeDigits(input: String): String {
        if (input.isEmpty()) return input
        val sb = StringBuilder(input.length)
        for (ch in input) {
            when (ch) {
                in '০'..'৯' -> sb.append(('0'.code + (ch.code - '০'.code)).toChar())
                in '०'..'९' -> sb.append(('0'.code + (ch.code - '०'.code)).toChar())
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    private class ExpressionParser(private val input: String) {
        private var pos = -1
        private var ch = 0

        private fun nextChar() {
            ch = if (++pos < input.length) input[pos].code else -1
        }

        private fun eat(charToEat: Int): Boolean {
            while (ch == ' '.code) nextChar()
            if (ch == charToEat) {
                nextChar()
                return true
            }
            return false
        }

        fun parse(): Double {
            nextChar()
            val x = parseExpression()
            while (ch == ' '.code) nextChar()
            if (pos < input.length) {
                throw IllegalArgumentException("Unexpected '${ch.toChar()}'")
            }
            return x
        }

        private fun parseExpression(): Double {
            var x = parseTerm()
            while (true) {
                when {
                    eat('+'.code) -> x += parseTerm()
                    eat('-'.code) -> x -= parseTerm()
                    else -> return x
                }
            }
        }

        private fun parseTerm(): Double {
            var x = parseFactor()
            while (true) {
                when {
                    eat('*'.code) -> x *= parseFactor()
                    eat('/'.code) -> {
                        val divisor = parseFactor()
                        if (divisor == 0.0) throw ArithmeticException("Division by zero")
                        x /= divisor
                    }
                    eat('%'.code) -> {
                        val mod = parseFactor()
                        if (mod == 0.0) throw ArithmeticException("Modulo by zero")
                        x %= mod
                    }
                    else -> return x
                }
            }
        }

        private fun parseFactor(): Double {
            if (eat('+'.code)) return parseFactor()
            if (eat('-'.code)) return -parseFactor()

            var x: Double
            val startPos = pos
            if (eat('('.code)) {
                x = parseExpression()
                if (!eat(')'.code)) throw IllegalArgumentException("Missing ')'")
            } else if ((ch in '0'.code..'9'.code) || ch == '.'.code) {
                while ((ch in '0'.code..'9'.code) || ch == '.'.code) nextChar()
                x = input.substring(startPos, pos).toDouble()
            } else if (ch in 'a'.code..'z'.code || ch in 'A'.code..'Z'.code) {
                while (ch in 'a'.code..'z'.code || ch in 'A'.code..'Z'.code) nextChar()
                val func = input.substring(startPos, pos).lowercase(Locale.US)
                if (func == "pi") {
                    x = PI
                } else if (func == "e") {
                    x = kotlin.math.E
                } else {
                    val arg = parseFactor()
                    x = when (func) {
                        "sqrt" -> {
                            if (arg < 0) throw IllegalArgumentException("Square root of negative")
                            sqrt(arg)
                        }
                        "abs" -> abs(arg)
                        "ln" -> {
                            if (arg <= 0) throw IllegalArgumentException("Logarithm of non-positive")
                            ln(arg)
                        }
                        "log", "logten" -> {
                            if (arg <= 0) throw IllegalArgumentException("Logarithm of non-positive")
                            log10(arg)
                        }
                        "round" -> round(arg)
                        "ceil" -> ceil(arg)
                        "floor" -> floor(arg)
                        else -> throw IllegalArgumentException("Unknown function '$func'")
                    }
                }
            } else {
                throw IllegalArgumentException("Unexpected character '${ch.toChar()}'")
            }

            if (eat('^'.code)) {
                x = x.pow(parseFactor())
            }
            return x
        }
    }
}
