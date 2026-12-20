package com.example.tools

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.security.SecureRandom
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.Period
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Modular toolkit for health/finance/academic math, exact date & timezone calculations,
 * fuel trip costing, Unix timestamps, and cryptographically fair randomization.
 */
object ExtendedLifeMathToolkit {

    private val secureRandom = SecureRandom()

    fun calculateBmi(
        weight: Double,
        weightUnit: String,
        height: Double,
        heightUnit: String
    ): Pair<JsonObject, String> {
        if (weight <= 0.0 || height <= 0.0) {
            return failure("Weight and height must be positive numbers.")
        }
        val weightKg = when (weightUnit.trim().lowercase(Locale.US)) {
            "lb", "lbs", "pound", "pounds" -> weight * 0.45359237
            else -> weight
        }
        val heightMeters = when (heightUnit.trim().lowercase(Locale.US)) {
            "m", "meter", "meters" -> height
            "ft", "foot", "feet" -> height * 0.3048
            "in", "inch", "inches" -> height * 0.0254
            else -> if (height < 3.0) height else height / 100.0
        }
        if (heightMeters <= 0.3) return failure("Height appears too small.")
        val bmi = weightKg / (heightMeters * heightMeters)
        val category = when {
            bmi < 18.5 -> "Underweight"
            bmi < 25.0 -> "Normal weight"
            bmi < 30.0 -> "Overweight"
            else -> "Obese"
        }
        val idealMinKg = 18.5 * heightMeters * heightMeters
        val idealMaxKg = 24.9 * heightMeters * heightMeters
        val msg = String.format(
            Locale.US,
            "BMI: %.1f (%s). Healthy weight range for this height: %.1f - %.1f kg.",
            bmi, category, idealMinKg, idealMaxKg
        )
        return buildJsonObject {
            put("success", true)
            put("bmi", (bmi * 10.0).roundToInt() / 10.0)
            put("category", category)
            put("healthyMinKg", (idealMinKg * 10.0).roundToInt() / 10.0)
            put("healthyMaxKg", (idealMaxKg * 10.0).roundToInt() / 10.0)
            put("message", msg)
        } to msg
    }

    fun calculateLoanEmi(
        principal: Double,
        annualRatePercent: Double,
        tenureMonths: Int
    ): Pair<JsonObject, String> {
        if (principal <= 0.0 || tenureMonths <= 0 || annualRatePercent < 0.0) {
            return failure("Principal and tenureMonths must be positive, and interest rate cannot be negative.")
        }
        val monthlyRate = (annualRatePercent / 12.0) / 100.0
        val emi = if (monthlyRate == 0.0) {
            principal / tenureMonths
        } else {
            val factor = (1.0 + monthlyRate).pow(tenureMonths)
            (principal * monthlyRate * factor) / (factor - 1.0)
        }
        val totalPayment = emi * tenureMonths
        val totalInterest = (totalPayment - principal).coerceAtLeast(0.0)
        val msg = String.format(
            Locale.US,
            "Monthly EMI: %.2f | Total Interest: %.2f | Total Payable: %.2f (%d months at %.2f%% p.a.).",
            emi, totalInterest, totalPayment, tenureMonths, annualRatePercent
        )
        return buildJsonObject {
            put("success", true)
            put("monthlyEmi", round2(emi))
            put("totalInterest", round2(totalInterest))
            put("totalPayment", round2(totalPayment))
            put("tenureMonths", tenureMonths)
            put("message", msg)
        } to msg
    }

    fun calculateTipAndSplit(
        billAmount: Double,
        tipPercent: Double,
        taxPercent: Double,
        splitCount: Int
    ): Pair<JsonObject, String> {
        if (billAmount < 0.0 || splitCount <= 0) {
            return failure("Provide a non-negative bill amount and at least 1 person.")
        }
        val tax = billAmount * (taxPercent.coerceAtLeast(0.0) / 100.0)
        val tip = billAmount * (tipPercent.coerceAtLeast(0.0) / 100.0)
        val total = billAmount + tax + tip
        val perPerson = total / splitCount
        val msg = String.format(
            Locale.US,
            "Bill %.2f + Tax %.2f + Tip %.2f = Total %.2f | Per person (%d): %.2f.",
            billAmount, tax, tip, total, splitCount, perPerson
        )
        return buildJsonObject {
            put("success", true)
            put("taxAmount", round2(tax))
            put("tipAmount", round2(tip))
            put("totalAmount", round2(total))
            put("perPersonAmount", round2(perPerson))
            put("splitCount", splitCount)
            put("message", msg)
        } to msg
    }

    fun calculateDiscountPrice(
        originalPrice: Double,
        discountPercent: Double,
        extraDiscountPercent: Double,
        taxPercent: Double
    ): Pair<JsonObject, String> {
        if (originalPrice < 0.0) return failure("Original price cannot be negative.")
        val d1 = discountPercent.coerceIn(0.0, 100.0)
        val d2 = extraDiscountPercent.coerceIn(0.0, 100.0)
        val afterD1 = originalPrice * (1.0 - d1 / 100.0)
        val afterBoth = afterD1 * (1.0 - d2 / 100.0)
        val savings = originalPrice - afterBoth
        val tax = afterBoth * (taxPercent.coerceAtLeast(0.0) / 100.0)
        val finalPrice = afterBoth + tax
        val msg = String.format(
            Locale.US,
            "Final price: %.2f (You save %.2f before %.1f%% tax from %.2f).",
            finalPrice, savings, taxPercent.coerceAtLeast(0.0), originalPrice
        )
        return buildJsonObject {
            put("success", true)
            put("discountedSubtotal", round2(afterBoth))
            put("savings", round2(savings))
            put("taxAmount", round2(tax))
            put("finalPrice", round2(finalPrice))
            put("message", msg)
        } to msg
    }

    fun calculateAgeExact(birthDateStr: String): Pair<JsonObject, String> {
        val dob = parseLocalDate(birthDateStr)
            ?: return failure("Use YYYY-MM-DD format for birth_date (for example: 1998-05-14).")
        val today = LocalDate.now()
        if (dob.isAfter(today)) return failure("Birth date cannot be in the future.")
        val period = Period.between(dob, today)
        val totalDays = ChronoUnit.DAYS.between(dob, today)
        var nextBirthday = dob.withYear(today.year)
        if (!nextBirthday.isAfter(today) && nextBirthday != today) {
            nextBirthday = nextBirthday.plusYears(1)
        }
        val daysToBirthday = ChronoUnit.DAYS.between(today, nextBirthday)
        val bornDay = dob.dayOfWeek.name.lowercase().replaceFirstChar { it.uppercaseChar() }
        val birthdayNote = if (daysToBirthday == 0L) "Happy Birthday today!" else "$daysToBirthday day(s) until next birthday"
        val msg = "Age: ${period.years} years, ${period.months} months, ${period.days} days ($totalDays total days). Born on a $bornDay; $birthdayNote."
        return buildJsonObject {
            put("success", true)
            put("years", period.years)
            put("months", period.months)
            put("days", period.days)
            put("totalDays", totalDays)
            put("daysUntilNextBirthday", daysToBirthday)
            put("bornDayOfWeek", bornDay)
            put("message", msg)
        } to msg
    }

    fun calculateDateDifference(
        startDateStr: String,
        endDateStr: String,
        addDays: Int?
    ): Pair<JsonObject, String> {
        val start = if (startDateStr.isBlank() || startDateStr.equals("today", true)) {
            LocalDate.now()
        } else {
            parseLocalDate(startDateStr)
                ?: return failure("Invalid start_date '$startDateStr'. Use YYYY-MM-DD.")
        }
        if (addDays != null) {
            val target = start.plusDays(addDays.toLong())
            val dow = target.dayOfWeek.name.lowercase().replaceFirstChar { it.uppercaseChar() }
            val msg = "$start ${if (addDays >= 0) "+" else ""} $addDays day(s) = $target ($dow)."
            return buildJsonObject {
                put("success", true)
                put("startDate", start.toString())
                put("resultDate", target.toString())
                put("dayOfWeek", dow)
                put("message", msg)
            } to msg
        }
        val end = if (endDateStr.isBlank() || endDateStr.equals("today", true)) {
            LocalDate.now()
        } else {
            parseLocalDate(endDateStr)
                ?: return failure("Invalid end_date '$endDateStr'. Use YYYY-MM-DD.")
        }
        val totalDays = ChronoUnit.DAYS.between(start, end)
        val absDays = kotlin.math.abs(totalDays)
        val weeks = absDays / 7
        val remDays = absDays % 7
        val earlier = if (start.isBefore(end)) start else end
        val later = if (start.isBefore(end)) end else start
        val period = Period.between(earlier, later)
        val msg = "Between $start and $end: $totalDays day(s) ($weeks weeks, $remDays days; ${period.years}y ${period.months}m ${period.days}d)."
        return buildJsonObject {
            put("success", true)
            put("totalDays", totalDays)
            put("weeks", weeks)
            put("remainingDays", remDays)
            put("message", msg)
        } to msg
    }

    fun worldClockConvert(
        targetZoneInput: String,
        sourceZoneInput: String,
        timeInput: String
    ): Pair<JsonObject, String> {
        val targetZone = resolveZoneId(targetZoneInput)
            ?: return failure("Unknown target city or timezone '$targetZoneInput'.")
        val sourceZone = if (sourceZoneInput.isBlank()) {
            ZoneId.systemDefault()
        } else {
            resolveZoneId(sourceZoneInput) ?: return failure("Unknown source city or timezone '$sourceZoneInput'.")
        }
        val baseZdt = if (timeInput.isBlank()) {
            ZonedDateTime.now(sourceZone)
        } else {
            val clean = SmartUtilityEngine.normalizeDigits(timeInput).trim()
            val parsedTime = runCatching { LocalTime.parse(clean, DateTimeFormatter.ofPattern("H:mm")) }.getOrNull()
                ?: runCatching { LocalTime.parse(clean.uppercase(Locale.US), DateTimeFormatter.ofPattern("h:mm a", Locale.US)) }.getOrNull()
                ?: return failure("Use time format like '14:30' or '2:30 PM', or leave blank for current live time.")
            ZonedDateTime.of(LocalDate.now(sourceZone), parsedTime, sourceZone)
        }
        val converted = baseZdt.withZoneSameInstant(targetZone)
        val fmt = DateTimeFormatter.ofPattern("EEE, MMM d, yyyy h:mm a z", Locale.US)
        val msg = "${baseZdt.format(fmt)} -> ${converted.format(fmt)}."
        return buildJsonObject {
            put("success", true)
            put("sourceTime", baseZdt.format(fmt))
            put("targetTime", converted.format(fmt))
            put("targetZone", targetZone.id)
            put("message", msg)
        } to msg
    }

    fun countBusinessDays(
        startDateStr: String,
        endDateStr: String,
        weekendPattern: String
    ): Pair<JsonObject, String> {
        val start = parseLocalDate(startDateStr)
            ?: return failure("Invalid start_date '$startDateStr'. Use YYYY-MM-DD.")
        val end = parseLocalDate(endDateStr)
            ?: return failure("Invalid end_date '$endDateStr'. Use YYYY-MM-DD.")
        val weekendDays = when (weekendPattern.trim().uppercase(Locale.US)) {
            "FRI_SAT", "BANGLADESH", "BD" -> setOf(DayOfWeek.FRIDAY, DayOfWeek.SATURDAY)
            "FRI_ONLY" -> setOf(DayOfWeek.FRIDAY)
            else -> setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)
        }
        val first = if (!start.isAfter(end)) start else end
        val last = if (!start.isAfter(end)) end else start
        var cur = first
        var working = 0
        var total = 0
        while (!cur.isAfter(last) && total < 40_000) {
            total++
            if (cur.dayOfWeek !in weekendDays) working++
            cur = cur.plusDays(1)
        }
        val msg = "From $first to $last: $working working day(s) out of $total total calendar day(s) (weekend: ${weekendDays.joinToString("/")})."
        return buildJsonObject {
            put("success", true)
            put("workingDays", working)
            put("totalCalendarDays", total)
            put("weekendDays", total - working)
            put("message", msg)
        } to msg
    }

    fun calculateGpaCgpa(
        gradesCsv: String,
        creditsCsv: String,
        scale: Double
    ): Pair<JsonObject, String> {
        val cleanGrades = SmartUtilityEngine.normalizeDigits(gradesCsv)
            .split(',', '\n', ';', ' ')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (cleanGrades.isEmpty()) return failure("Provide comma-separated grades or grade points (e.g. '4.0, 3.75, A, B+').")
        val maxScale = if (scale > 0.0) scale else 4.0
        val points = cleanGrades.mapNotNull { token ->
            token.toDoubleOrNull() ?: letterGradeToPoint(token, maxScale)
        }
        if (points.size != cleanGrades.size) {
            return failure("Could not parse all grade entries in '$gradesCsv'.")
        }
        val credits = SmartUtilityEngine.normalizeDigits(creditsCsv)
            .split(',', '\n', ';', ' ')
            .mapNotNull { it.trim().takeIf { s -> s.isNotEmpty() }?.toDoubleOrNull() }
        var weightedSum = 0.0
        var creditSum = 0.0
        for (i in points.indices) {
            val cr = credits.getOrNull(i)?.takeIf { it > 0.0 } ?: 1.0
            weightedSum += points[i] * cr
            creditSum += cr
        }
        val gpa = if (creditSum > 0.0) weightedSum / creditSum else 0.0
        val msg = String.format(
            Locale.US,
            "Calculated GPA/CGPA: %.2f / %.1f across %d course(s) (total credits: %.1f).",
            gpa, maxScale, points.size, creditSum
        )
        return buildJsonObject {
            put("success", true)
            put("gpa", round2(gpa))
            put("scale", maxScale)
            put("courseCount", points.size)
            put("totalCredits", round2(creditSum))
            put("message", msg)
        } to msg
    }

    fun calculateCompoundInterest(
        principal: Double,
        monthlyContribution: Double,
        annualRatePercent: Double,
        years: Double,
        compoundsPerYear: Int
    ): Pair<JsonObject, String> {
        if (principal < 0.0 || monthlyContribution < 0.0 || years <= 0.0 || annualRatePercent < 0.0) {
            return failure("Provide valid non-negative principal/contribution/rate and positive years.")
        }
        val n = compoundsPerYear.coerceIn(1, 365)
        val r = annualRatePercent / 100.0
        val principalFuture = if (r == 0.0) principal else principal * (1.0 + r / n).pow(n * years)
        val months = (years * 12.0).roundToInt().coerceAtLeast(1)
        val monthlyRate = r / 12.0
        val contribFuture = if (monthlyContribution == 0.0) {
            0.0
        } else if (monthlyRate == 0.0) {
            monthlyContribution * months
        } else {
            monthlyContribution * (((1.0 + monthlyRate).pow(months) - 1.0) / monthlyRate)
        }
        val maturity = principalFuture + contribFuture
        val totalInvested = principal + (monthlyContribution * months)
        val profit = (maturity - totalInvested).coerceAtLeast(0.0)
        val msg = String.format(
            Locale.US,
            "Maturity amount: %.2f after %.1f year(s) | Invested: %.2f | Profit: %.2f.",
            maturity, years, totalInvested, profit
        )
        return buildJsonObject {
            put("success", true)
            put("maturityAmount", round2(maturity))
            put("totalInvested", round2(totalInvested))
            put("totalProfit", round2(profit))
            put("message", msg)
        } to msg
    }

    fun rollDiceOrPickRandom(
        mode: String,
        optionsCsv: String,
        minVal: Int,
        maxVal: Int,
        diceExpr: String
    ): Pair<JsonObject, String> {
        val kind = mode.trim().lowercase().ifBlank {
            when {
                optionsCsv.isNotBlank() -> "pick"
                diceExpr.isNotBlank() -> "dice"
                else -> "range"
            }
        }
        return when (kind) {
            "coin" -> {
                val flip = if (secureRandom.nextBoolean()) "Heads" else "Tails"
                val msg = "Coin flip result: $flip."
                buildJsonObject {
                    put("success", true)
                    put("result", flip)
                    put("message", msg)
                } to msg
            }
            "dice" -> {
                val expr = diceExpr.trim().lowercase().ifBlank { "1d6" }
                val match = Regex("""^(\d{1,2})d(\d{1,4})$""").matchEntire(expr)
                    ?: return failure("Use dice notation like '1d6', '2d6', or '1d20'.")
                val count = match.groupValues[1].toInt().coerceIn(1, 20)
                val sides = match.groupValues[2].toInt().coerceIn(2, 1000)
                val rolls = List(count) { secureRandom.nextInt(sides) + 1 }
                val total = rolls.sum()
                val msg = "Rolled $count×d$sides: ${rolls.joinToString(", ")} (Total: $total)."
                buildJsonObject {
                    put("success", true)
                    put("rolls", buildJsonArray { rolls.forEach { add(JsonPrimitive(it)) } })
                    put("total", total)
                    put("message", msg)
                } to msg
            }
            "pick", "shuffle" -> {
                val items = optionsCsv.split(',', '\n', '|').map { it.trim() }.filter { it.isNotEmpty() }
                if (items.isEmpty()) return failure("Provide comma-separated options to pick from or shuffle.")
                if (kind == "shuffle") {
                    val shuffled = items.toMutableList().apply { java.util.Collections.shuffle(this, secureRandom) }
                    val msg = "Shuffled order: ${shuffled.joinToString(", ")}."
                    buildJsonObject {
                        put("success", true)
                        put("shuffled", buildJsonArray { shuffled.forEach { add(JsonPrimitive(it)) } })
                        put("message", msg)
                    } to msg
                } else {
                    val picked = items[secureRandom.nextInt(items.size)]
                    val msg = "Picked random choice: $picked."
                    buildJsonObject {
                        put("success", true)
                        put("picked", picked)
                        put("message", msg)
                    } to msg
                }
            }
            else -> {
                val low = minOf(minVal, maxVal)
                val high = maxOf(minVal, maxVal)
                val span = (high.toLong() - low.toLong() + 1L).coerceIn(1L, Int.MAX_VALUE.toLong()).toInt()
                val chosen = low + secureRandom.nextInt(span)
                val msg = "Random integer between $low and $high: $chosen."
                buildJsonObject {
                    put("success", true)
                    put("value", chosen)
                    put("message", msg)
                } to msg
            }
        }
    }

    fun convertUnixTimestamp(
        timestampInput: String,
        dateIsoInput: String,
        unit: String
    ): Pair<JsonObject, String> {
        if (timestampInput.isNotBlank()) {
            val clean = SmartUtilityEngine.normalizeDigits(timestampInput).trim().toLongOrNull()
                ?: return failure("Invalid numeric timestamp '$timestampInput'.")
            val millis = if (unit.equals("ms", true) || unit.equals("millis", true) || kotlin.math.abs(clean) >= 100_000_000_000L) {
                clean
            } else {
                clean * 1000L
            }
            val instant = Instant.ofEpochMilli(millis)
            val utc = ZonedDateTime.ofInstant(instant, ZoneId.of("UTC"))
            val local = ZonedDateTime.ofInstant(instant, ZoneId.systemDefault())
            val fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss z", Locale.US)
            val msg = "Epoch $clean -> Local: ${local.format(fmt)} | UTC: ${utc.format(fmt)}."
            return buildJsonObject {
                put("success", true)
                put("epochSeconds", millis / 1000L)
                put("epochMillis", millis)
                put("localTime", local.format(fmt))
                put("utcTime", utc.format(fmt))
                put("message", msg)
            } to msg
        }
        val cleanIso = dateIsoInput.trim().ifBlank { Instant.now().toString() }
        val instant = runCatching { Instant.parse(cleanIso) }.getOrNull()
            ?: runCatching { LocalDateTime.parse(cleanIso.replace(' ', 'T')).atZone(ZoneId.systemDefault()).toInstant() }.getOrNull()
            ?: parseLocalDate(cleanIso)?.atStartOfDay(ZoneId.systemDefault())?.toInstant()
            ?: return failure("Provide a Unix timestamp or ISO date like '2026-12-18' or '2026-12-18T14:30:00'.")
        val sec = instant.epochSecond
        val ms = instant.toEpochMilli()
        val msg = "$cleanIso -> Epoch seconds: $sec | Millis: $ms."
        return buildJsonObject {
            put("success", true)
            put("epochSeconds", sec)
            put("epochMillis", ms)
            put("message", msg)
        } to msg
    }

    fun calculateFuelTripCost(
        distanceKm: Double,
        efficiencyKmPerL: Double,
        fuelPricePerL: Double,
        passengers: Int
    ): Pair<JsonObject, String> {
        if (distanceKm < 0.0 || efficiencyKmPerL <= 0.0 || fuelPricePerL < 0.0) {
            return failure("Distance and fuel price must be non-negative, and mileage/efficiency must be positive.")
        }
        val count = passengers.coerceAtLeast(1)
        val liters = distanceKm / efficiencyKmPerL
        val totalCost = liters * fuelPricePerL
        val perPerson = totalCost / count
        val msg = String.format(
            Locale.US,
            "Trip %.1f km at %.1f km/L requires %.2f L fuel (Total cost: %.2f%s).",
            distanceKm,
            efficiencyKmPerL,
            liters,
            totalCost,
            if (count > 1) String.format(Locale.US, ", %.2f per person", perPerson) else ""
        )
        return buildJsonObject {
            put("success", true)
            put("litersNeeded", round2(liters))
            put("totalCost", round2(totalCost))
            put("perPersonCost", round2(perPerson))
            put("message", msg)
        } to msg
    }

    private fun parseLocalDate(raw: String): LocalDate? {
        val clean = SmartUtilityEngine.normalizeDigits(raw).trim()
        if (clean.isBlank()) return null
        return runCatching { LocalDate.parse(clean, DateTimeFormatter.ISO_LOCAL_DATE) }.getOrNull()
            ?: runCatching { LocalDate.parse(clean, DateTimeFormatter.ofPattern("d/M/yyyy", Locale.US)) }.getOrNull()
            ?: runCatching { LocalDate.parse(clean, DateTimeFormatter.ofPattern("d-M-yyyy", Locale.US)) }.getOrNull()
    }

    private fun resolveZoneId(raw: String): ZoneId? {
        val clean = raw.trim()
        if (clean.isBlank()) return null
        val alias = when (clean.lowercase(Locale.US)) {
            "dhaka", "chittagong", "chattogram", "sylhet", "rajshahi", "khulna", "bangladesh", "bd" -> "Asia/Dhaka"
            "london", "uk" -> "Europe/London"
            "new york", "nyc", "est", "edt" -> "America/New_York"
            "chicago", "texas", "cst", "cdt" -> "America/Chicago"
            "los angeles", "la", "san francisco", "california", "pst", "pdt" -> "America/Los_Angeles"
            "dubai", "abu dhabi", "uae" -> "Asia/Dubai"
            "doha", "qatar" -> "Asia/Qatar"
            "riyadh", "jeddah", "makkah", "mecca", "saudi", "saudi arabia" -> "Asia/Riyadh"
            "kolkata", "india", "delhi", "mumbai", "ist" -> "Asia/Kolkata"
            "karachi", "lahore", "islamabad", "pakistan" -> "Asia/Karachi"
            "kathmandu", "nepal" -> "Asia/Kathmandu"
            "colombo", "sri lanka" -> "Asia/Colombo"
            "kuala lumpur", "malaysia" -> "Asia/Kuala_Lumpur"
            "bangkok", "thailand" -> "Asia/Bangkok"
            "hong kong" -> "Asia/Hong_Kong"
            "beijing", "shanghai", "china" -> "Asia/Shanghai"
            "seoul", "korea", "south korea" -> "Asia/Seoul"
            "tokyo", "japan" -> "Asia/Tokyo"
            "singapore" -> "Asia/Singapore"
            "paris", "france" -> "Europe/Paris"
            "berlin", "germany" -> "Europe/Berlin"
            "istanbul", "turkey" -> "Europe/Istanbul"
            "sydney", "australia" -> "Australia/Sydney"
            "toronto", "canada" -> "America/Toronto"
            "utc", "gmt" -> "UTC"
            else -> clean
        }
        return runCatching { ZoneId.of(alias) }.getOrNull()
    }

    private fun letterGradeToPoint(grade: String, scale: Double): Double? {
        return when (grade.trim().uppercase(Locale.US)) {
            "A+" -> if (scale >= 4.5) 5.0 else 4.0
            "A" -> 4.0
            "A-" -> if (scale >= 4.5) 3.5 else 3.7
            "B+" -> 3.3
            "B" -> 3.0
            "B-" -> 2.7
            "C+" -> 2.3
            "C" -> 2.0
            "C-" -> 1.7
            "D+" -> 1.3
            "D" -> 1.0
            "F" -> 0.0
            else -> null
        }
    }

    private fun round2(value: Double): Double = (value * 100.0).roundToInt() / 100.0

    private fun failure(message: String): Pair<JsonObject, String> =
        buildJsonObject {
            put("success", false)
            put("message", message)
        } to message
}
