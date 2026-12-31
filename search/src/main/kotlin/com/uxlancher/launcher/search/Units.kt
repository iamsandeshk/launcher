package com.uxlancher.launcher.search

import java.util.Locale

data class Conversion(val from: Double, val fromUnit: String, val to: Double, val toUnit: String)

object Units {
    private class U(val symbol: String, val kind: String, val factor: Double, val offset: Double = 0.0, vararg val names: String)

    // Value in base units = value * factor + offset.
    private val all = listOf(
        U("km", "len", 1000.0, 0.0, "km", "kms", "kilometer", "kilometers", "kilometre", "kilometres"), U("m", "len", 1.0, 0.0, "m", "meter", "meters", "metre", "metres"),
        U("cm", "len", .01, 0.0, "cm", "centimeter", "centimeters", "centimetre", "centimetres"), U("mm", "len", .001, 0.0, "mm", "millimeter", "millimeters", "millimetre", "millimetres"),
        U("mi", "len", 1609.344, 0.0, "mi", "mile", "miles"), U("yd", "len", .9144, 0.0, "yd", "yard", "yards"), U("ft", "len", .3048, 0.0, "ft", "foot", "feet"), U("in", "len", .0254, 0.0, "in", "inch", "inches"),
        U("nmi", "len", 1852.0, 0.0, "nmi", "nautical mile", "nautical miles"),
        U("kg", "mass", 1.0, 0.0, "kg", "kgs", "kilo", "kilos", "kilogram", "kilograms"), U("g", "mass", .001, 0.0, "g", "gram", "grams"), U("mg", "mass", 1e-6, 0.0, "mg", "milligram", "milligrams"),
        U("lb", "mass", .45359237, 0.0, "lb", "lbs", "pound", "pounds"), U("oz", "mass", .028349523125, 0.0, "oz", "ounce", "ounces"), U("st", "mass", 6.35029318, 0.0, "st", "stone", "stones"), U("t", "mass", 1000.0, 0.0, "t", "ton", "tons", "tonne", "tonnes"),
        U("°C", "temp", 1.0, 0.0, "c", "°c", "celsius"), U("°F", "temp", 5.0 / 9, -160.0 / 9, "f", "°f", "fahrenheit"), U("K", "temp", 1.0, -273.15, "k", "kelvin"),
        U("L", "vol", 1.0, 0.0, "l", "liter", "liters", "litre", "litres"), U("ml", "vol", .001, 0.0, "ml", "milliliter", "milliliters", "millilitre", "millilitres"),
        U("gal", "vol", 3.785411784, 0.0, "gal", "gallon", "gallons"), U("qt", "vol", .946352946, 0.0, "qt", "quart", "quarts"), U("pt", "vol", .473176473, 0.0, "pt", "pint", "pints"), U("cup", "vol", .2365882365, 0.0, "cup", "cups"),
        U("fl oz", "vol", .0295735295625, 0.0, "fl oz", "fluid ounce", "fluid ounces"), U("tbsp", "vol", .01478676478125, 0.0, "tbsp", "tablespoon", "tablespoons"), U("tsp", "vol", .00492892159375, 0.0, "tsp", "teaspoon", "teaspoons"),
        U("km/h", "speed", 1 / 3.6, 0.0, "km/h", "kmh", "kph"), U("mph", "speed", .44704, 0.0, "mph"), U("m/s", "speed", 1.0, 0.0, "m/s", "mps"), U("kn", "speed", 1852 / 3600.0, 0.0, "kn", "knot", "knots"),
        U("m²", "area", 1.0, 0.0, "m2", "m²", "sqm", "square meter", "square meters", "square metres"), U("ft²", "area", .09290304, 0.0, "ft2", "ft²", "sqft", "square foot", "square feet"), U("km²", "area", 1e6, 0.0, "km2", "km²", "square kilometers"),
        U("ha", "area", 1e4, 0.0, "ha", "hectare", "hectares"), U("ac", "area", 4046.8564224, 0.0, "ac", "acre", "acres"),
        U("B", "data", 1.0, 0.0, "b", "byte", "bytes"), U("KB", "data", 1e3, 0.0, "kb", "kilobyte", "kilobytes"), U("MB", "data", 1e6, 0.0, "mb", "megabyte", "megabytes"), U("GB", "data", 1e9, 0.0, "gb", "gigabyte", "gigabytes"), U("TB", "data", 1e12, 0.0, "tb", "terabyte", "terabytes"),
        U("KiB", "data", 1024.0, 0.0, "kib"), U("MiB", "data", 1048576.0, 0.0, "mib"), U("GiB", "data", 1073741824.0, 0.0, "gib"),
        U("s", "time", 1.0, 0.0, "s", "sec", "secs", "second", "seconds"), U("min", "time", 60.0, 0.0, "min", "mins", "minute", "minutes"), U("h", "time", 3600.0, 0.0, "h", "hr", "hrs", "hour", "hours"), U("d", "time", 86400.0, 0.0, "d", "day", "days"), U("wk", "time", 604800.0, 0.0, "week", "weeks"),
        U("kPa", "press", 1.0, 0.0, "kpa"), U("bar", "press", 100.0, 0.0, "bar", "bars"), U("psi", "press", 6.894757293168, 0.0, "psi"), U("atm", "press", 101.325, 0.0, "atm"),
        U("kJ", "energy", 1.0, 0.0, "kj", "kilojoule", "kilojoules"), U("kcal", "energy", 4.184, 0.0, "kcal", "calorie", "calories"), U("kWh", "energy", 3600.0, 0.0, "kwh"),
    )
    private val byName = all.flatMap { u -> u.names.map { it to u } }.toMap()
    private val defaults = mapOf("km" to "mi", "mi" to "km", "m" to "ft", "ft" to "m", "cm" to "in", "in" to "cm", "kg" to "lb", "lb" to "kg", "°C" to "°F", "°F" to "°C", "km/h" to "mph", "mph" to "km/h", "L" to "gal", "gal" to "L", "oz" to "g", "g" to "oz")
    private val pattern = Regex("""^(-?[\d.,]+)\s*(.+?)(?:\s+(?:to|in|into|as|=)\s+(.+))?$""")
    private val reverse = Regex("""^how many (.+?) (?:are |is )?(?:there )?in (?:a |an |one )?(-?[\d.,]+)?\s*(.+)$""")

    fun convert(q: String): Conversion? {
        val s = q.lowercase(Locale.ROOT).trim().removePrefix("convert ").removePrefix("what is ").removePrefix("what's ").trimEnd('?', ' ')
        reverse.find(s)?.let { m -> return calc(if (m.groupValues[2].isEmpty()) 1.0 else number(m.groupValues[2]) ?: return null, byName[m.groupValues[3].trim()], byName[m.groupValues[1].trim()]) }
        val m = pattern.find(s) ?: return null
        val v = number(m.groupValues[1]) ?: return null
        val from = byName[m.groupValues[2].trim()] ?: return null
        val to = if (m.groupValues[3].isEmpty()) defaults[from.symbol]?.let { d -> all.first { it.symbol == d } } else byName[m.groupValues[3].trim()]
        return calc(v, from, to)
    }
    private fun calc(v: Double, from: U?, to: U?): Conversion? {
        if (from == null || to == null || from.kind != to.kind || from === to) return null
        if (from.kind == "temp" && v * from.factor + from.offset < -273.15 - 1e-9) return null
        return Conversion(v, from.symbol, (v * from.factor + from.offset - to.offset) / to.factor, to.symbol)
    }
    internal fun number(s: String) = s.replace(Regex(""",(?=\d{3}(\D|$))"""), "").replace(',', '.').toDoubleOrNull()
}
