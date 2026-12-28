%dw 2.0
var suffix = "of rules"
var rules = [
    [/[áàâãä]/, "a"],
    [/[éèêë]/, "e"],
    [/ß/, "ss"],
    [/\./, " "]
]
fun isRule(value) = rules[0][1] == value
