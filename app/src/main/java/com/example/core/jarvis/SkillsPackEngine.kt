package com.example.core.jarvis

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tan

/**
 * Pure-Kotlin offline utilities & productivity engines (Addendum 8):
 * - Safe recursive-descent math calculator (zero eval / shell)
 * - Unit converter (distance, weight, temp, volume)
 * - Bangla Bongabdo date conversion
 * - Offline solar astronomical prayer time calculator (owner-set lat/lon)
 * - World clock helper
 */
object SkillsPackEngine {

    private val banglaMonths = arrayOf(
        "বৈশাখ", "জ্যৈষ্ঠ", "আষাঢ়", "শ্রাবণ", "ভাদ্র", "আশ্বিন",
        "কার্তিক", "অগ্রহায়ণ", "পৌষ", "মাঘ", "ফাল্গুন", "চৈত্র",
    )

    private val banglaMonthsEn = arrayOf(
        "Boishakh", "Joishtho", "Ashar", "Shrabon", "Bhadro", "Ashwin",
        "Kartik", "Ogrohayon", "Poush", "Magh", "Falgun", "Chaitro",
    )

    private val banglaDigits = charArrayOf('০', '১', '২', '৩', '৪', '৫', '৬', '৭', '৮', '৯')

    fun toBanglaDigits(s: String): String = buildString(s.length) {
        s.forEach { ch -> if (ch in '0'..'9') append(banglaDigits[ch - '0']) else append(ch) }
    }

    /** Revised Bangladesh Bangla Academy Bongabdo calendar conversion. */
    fun toBanglaDate(cal: Calendar = Calendar.getInstance(), inBanglaScript: Boolean = true): String {
        val gYear = cal.get(Calendar.YEAR)
        val gMonth = cal.get(Calendar.MONTH) + 1 // 1..12
        val gDay = cal.get(Calendar.DAY_OF_MONTH)
        val isLeap = (gYear % 4 == 0 && gYear % 100 != 0) || (gYear % 400 == 0)

        // Revised Bangla Academy month lengths (Boishakh..Chaitro)
        val monthLengths = intArrayOf(31, 31, 31, 31, 31, 31, 30, 30, 30, 30, if (isLeap) 30 else 29, 30)
        // Boishakh 1 falls on April 14
        val startOfYear = Calendar.getInstance(cal.timeZone).apply {
            clear()
            set(if (gMonth < 4 || (gMonth == 4 && gDay < 14)) gYear - 1 else gYear, Calendar.APRIL, 14)
        }
        val bYear = startOfYear.get(Calendar.YEAR) - 593
        val targetMidnight = Calendar.getInstance(cal.timeZone).apply {
            clear()
            set(gYear, gMonth - 1, gDay)
        }
        var daysSinceNewYear = ((targetMidnight.timeInMillis - startOfYear.timeInMillis) / 86_400_000L).toInt().coerceAtLeast(0)
        var mIdx = 0
        while (mIdx < 11 && daysSinceNewYear >= monthLengths[mIdx]) {
            daysSinceNewYear -= monthLengths[mIdx]
            mIdx++
        }
        val bDay = daysSinceNewYear + 1
        return if (inBanglaScript) {
            "${toBanglaDigits(bDay.toString())} ${banglaMonths[mIdx]}, ${toBanglaDigits(bYear.toString())} বঙ্গাব্দ"
        } else {
            "$bDay ${banglaMonthsEn[mIdx]}, $bYear BS"
        }
    }

    /** Offline astronomical prayer time calculation (Karachi/Bangladesh standard: Fajr 18°, Isha 18°, Hanafi/Shafi note). */
    fun calculatePrayerTimes(
        lat: Double = 23.8103,
        lon: Double = 90.4125,
        locationLabel: String = "Dhaka, BD",
        cal: Calendar = Calendar.getInstance(),
    ): String {
        val tzOffsetHours = cal.timeZone.getOffset(cal.timeInMillis) / 3_600_000.0
        val dayOfYear = cal.get(Calendar.DAY_OF_YEAR)
        val gamma = 2.0 * Math.PI / 365.0 * (dayOfYear - 1)
        val eqTime = 229.18 * (0.000075 + 0.001868 * cos(gamma) - 0.032077 * sin(gamma) - 0.014615 * cos(2 * gamma) - 0.040849 * sin(2 * gamma))
        val decl = 0.006918 - 0.399912 * cos(gamma) + 0.070257 * sin(gamma) - 0.006758 * cos(2 * gamma) + 0.000907 * sin(2 * gamma) - 0.002697 * cos(3 * gamma) + 0.00148 * sin(3 * gamma)

        val dhuhrHours = 12.0 + tzOffsetHours - lon / 15.0 - eqTime / 60.0
        fun hourAngle(zenithDeg: Double): Double {
            val latRad = Math.toRadians(lat)
            val cosHa = (cos(Math.toRadians(zenithDeg)) - sin(latRad) * sin(decl)) / (cos(latRad) * cos(decl))
            return Math.toDegrees(acos(cosHa.coerceIn(-1.0, 1.0))) / 15.0
        }
        val fajrHa = hourAngle(108.0) // 90 + 18
        val sunriseHa = hourAngle(90.833)
        val asrAngle = 90.0 - Math.toDegrees(atan(1.0 / (1.0 + tan(abs(Math.toRadians(lat) - decl))))) // Shafi'i shadow factor=1
        val asrHa = hourAngle(asrAngle)
        val ishaHa = hourAngle(108.0)

        fun fmt(h: Double): String {
            val norm = ((h % 24.0) + 24.0) % 24.0
            val hh = floor(norm).toInt()
            val mm = (((norm - hh) * 60.0) + 0.5).toInt() % 60
            val ampm = if (hh < 12) "AM" else "PM"
            val h12 = when {
                hh == 0 -> 12
                hh > 12 -> hh - 12
                else -> hh
            }
            return String.format(Locale.US, "%d:%02d %s", h12, mm, ampm)
        }

        return buildString {
            appendLine("Prayer Times ($locationLabel · offline solar calc):")
            appendLine("• Fajr:    ${fmt(dhuhrHours - fajrHa)}")
            appendLine("• Sunrise: ${fmt(dhuhrHours - sunriseHa)}")
            appendLine("• Dhuhr:   ${fmt(dhuhrHours)}")
            appendLine("• Asr:     ${fmt(dhuhrHours + asrHa)}")
            appendLine("• Maghrib: ${fmt(dhuhrHours + sunriseHa)}")
            append("• Isha:    ${fmt(dhuhrHours + ishaHa)}")
        }
    }

    fun formatWorldClock(now: Date = Date()): String {
        val zones = listOf(
            "Dhaka" to "Asia/Dhaka",
            "Kolkata" to "Asia/Kolkata",
            "Dubai" to "Asia/Dubai",
            "London" to "Europe/London",
            "New York" to "America/New_York",
            "Tokyo" to "Asia/Tokyo",
        )
        return zones.joinToString("\n") { (city, id) ->
            val fmt = SimpleDateFormat("hh:mm a · EEE, dd MMM", Locale.US)
            fmt.timeZone = TimeZone.getTimeZone(id)
            "• $city: ${fmt.format(now)}"
        }
    }

    /** Safe recursive-descent math expression evaluator (+ - * / ^ % parentheses). */
    fun evaluateMath(raw: String): Result<Double> = runCatching {
        val clean = raw.replace("×", "*").replace("÷", "/").replace(" ", "")
        require(clean.isNotBlank() && clean.length <= 128) { "Invalid math expression." }
        val parser = object {
            var pos = -1
            var ch = 0

            fun nextChar() {
                ch = if (++pos < clean.length) clean[pos].code else -1
            }

            fun eat(charToEat: Int): Boolean {
                if (ch == charToEat) {
                    nextChar()
                    return true
                }
                return false
            }

            fun parse(): Double {
                nextChar()
                val x = parseExpression()
                require(pos == clean.length) { "Unexpected character: '${ch.toChar()}'" }
                return x
            }

            fun parseExpression(): Double {
                var x = parseTerm()
                while (true) {
                    x = when {
                        eat('+'.code) -> x + parseTerm()
                        eat('-'.code) -> x - parseTerm()
                        else -> return x
                    }
                }
            }

            fun parseTerm(): Double {
                var x = parseFactor()
                while (true) {
                    x = when {
                        eat('*'.code) -> x * parseFactor()
                        eat('/'.code) -> {
                            val d = parseFactor()
                            require(d != 0.0) { "Division by zero." }
                            x / d
                        }
                        eat('%'.code) -> x % parseFactor()
                        else -> return x
                    }
                }
            }

            fun parseFactor(): Double {
                if (eat('+'.code)) return parseFactor()
                if (eat('-'.code)) return -parseFactor()
                var x: Double
                val startPos = pos
                if (eat('('.code)) {
                    x = parseExpression()
                    require(eat(')'.code)) { "Missing ')'" }
                } else if (ch in '0'.code..'9'.code || ch == '.'.code) {
                    while (ch in '0'.code..'9'.code || ch == '.'.code) nextChar()
                    x = clean.substring(startPos, pos).toDouble()
                } else {
                    error("Unexpected token at position $pos")
                }
                if (eat('^'.code)) x = x.pow(parseFactor())
                return x
            }
        }
        val res = parser.parse()
        require(res.isFinite()) { "Result is not finite." }
        res
    }

    /** Offline unit converter (km/mi, m/ft, kg/lb, g/oz, c/f, l/gal, mb/gb). */
    fun convertUnit(raw: String): Result<String> = runCatching {
        val m = Regex("([0-9]+(?:\\.[0-9]+)?)\\s*([a-zA-Z°]+)\\s+to\\s+([a-zA-Z°]+)", RegexOption.IGNORE_CASE).find(raw.trim())
            ?: error("Format: '10 km to mi' or '37 c to f'")
        val v = m.groupValues[1].toDouble()
        val from = m.groupValues[2].lowercase(Locale.US)
        val to = m.groupValues[3].lowercase(Locale.US)
        val out = when ("$from->$to") {
            "km->mi", "km->miles" -> v * 0.621371
            "mi->km", "miles->km" -> v / 0.621371
            "m->ft" -> v * 3.28084
            "ft->m" -> v / 3.28084
            "cm->in" -> v / 2.54
            "in->cm" -> v * 2.54
            "kg->lb", "kg->lbs" -> v * 2.20462
            "lb->kg", "lbs->kg" -> v / 2.20462
            "g->oz" -> v * 0.035274
            "oz->g" -> v / 0.035274
            "c->f", "°c->°f" -> (v * 9.0 / 5.0) + 32.0
            "f->c", "°f->°c" -> (v - 32.0) * 5.0 / 9.0
            "l->gal" -> v * 0.264172
            "gal->l" -> v / 0.264172
            "gb->mb" -> v * 1024.0
            "mb->gb" -> v / 1024.0
            "usd->bdt", "bdt->usd", "eur->bdt" -> error("Live currency rates require Online Mode (never fabricated offline).")
            else -> error("Unsupported unit conversion: $from → $to")
        }
        String.format(Locale.US, "%.4g %s = %.4g %s", v, from.uppercase(Locale.US), out, to.uppercase(Locale.US))
    }
}
