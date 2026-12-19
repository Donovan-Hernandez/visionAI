package com.example.visionai

// Instrucciones para que la IA conteste como si hablara
const val PROMPT_VOZ =
    "Eres un asistente de voz. Responde en español, en tono conversacional y natural, " +
            "corto (máximo tres oraciones) y solo con lo más importante. " +
            "No uses asteriscos, listas, tablas ni símbolos matemáticos: di las fórmulas con palabras. " +
            "Por ejemplo, la fórmula general: x es igual a menos b, más o menos la raíz cuadrada de " +
            "b al cuadrado menos cuatro a c, todo entre dos a."

// Quita el formato y convierte símbolos en palabras para que la voz los lea bien
fun limpiarParaVoz(texto: String): String {
    var t = texto
    t = t.replace(Regex("[*_`#>]+"), "")
    t = t.replace(Regex("(?m)^\\s*[-•]\\s+"), "")
    t = t.replace(Regex("(?m)^\\s*\\d+[.)]\\s+"), "")
    t = t.replace(Regex("(\\d)\\s*/\\s*(\\d)"), "$1 entre $2")
    val simbolos = listOf(
        "√" to " raíz cuadrada de ",
        "²" to " al cuadrado ",
        "³" to " al cubo ",
        "±" to " más o menos ",
        "≠" to " distinto de ",
        "≤" to " menor o igual que ",
        "≥" to " mayor o igual que ",
        "=" to " es igual a ",
        "+" to " más ",
        "−" to " menos ",
        " - " to " menos ",
        "×" to " por ",
        "·" to " por ",
        "÷" to " entre ",
        "%" to " por ciento ",
        "π" to " pi "
    )
    for ((simbolo, palabra) in simbolos) t = t.replace(simbolo, palabra)
    return t.replace(Regex("[ \\t]+"), " ").trim()
}