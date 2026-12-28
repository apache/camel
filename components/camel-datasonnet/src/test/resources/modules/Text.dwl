%dw 2.0
/**
 * Functions for texts, imported by the scripts of the corpus. A module has no --- and no body.
 */
import leftPad from dw::core::Strings
import * from modules::Rules

var suffix = "!"
var day = |2020-01-31|
var limits = { short: 3, long: 10 }

/** The first characters of a text. */
fun truncate(text: String, maxLength: Number): String =
    if (sizeOf(text) > maxLength) text[0 to (maxLength - 1)] else text

fun code(value: Number): String = leftPad(round(value * 100) as String, 8, "0")

fun clean(text: String, maxLength: Number): String = do {
    var plain = rules reduce ((rule, acc = lower(trim(text))) -> acc replace rule[0] with rule[1])
    ---
    truncate(upper(plain replace /\s+/ with " "), maxLength)
}

fun capitalize(text) = "capitalized by the module"
fun shout(text) = upper(text) ++ suffix
fun nextDay(date: Date) = date + |P1D|
// not used by any script: it cannot be converted, which must not matter
fun broken(value) = value update { case .a -> 1 }
