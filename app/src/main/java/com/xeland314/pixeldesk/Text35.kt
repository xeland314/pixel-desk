package com.xeland314.pixeldesk

import java.text.Normalizer

/** La letra de 3×5 píxeles que se usa dentro de la escena. Solo mayúsculas. */
object Text35 {
    private val MARKS = Regex("\\p{Mn}+")
    private val SPACES = Regex("\\s+")

    /** Mayúsculas, sin tildes ni signos que la letra no tenga. */
    fun clean(s: String) = MARKS.replace(Normalizer.normalize(s.uppercase(), Normalizer.Form.NFD), "")
        .map { if (it in GLYPHS || it == ' ') it else ' ' }.joinToString("").replace(SPACES, " ").trim()

    /** Parte [s] en renglones de [width] letras, por palabras si se puede. */
    fun wrap(s: String, width: Int, lines: Int): List<String> {
        val out = mutableListOf<String>()
        var line = ""
        for (word in clean(s).split(" ").flatMap { it.chunked(width) }) {
            if (word.isEmpty()) continue
            if (line.isEmpty()) line = word
            else if (line.length + 1 + word.length <= width) line += " $word"
            else { out += line; line = word }
        }
        if (line.isNotEmpty()) out += line
        return out.take(lines)
    }

    /** 15 bits por letra, fila a fila. */
    val GLYPHS = mapOf(
        '0' to "111101101101111", '1' to "010110010010111", '2' to "111001111100111", '3' to "111001111001111",
        '4' to "101101111001001", '5' to "111100111001111", '6' to "111100111101111", '7' to "111001001001001",
        '8' to "111101111101111", '9' to "111101111001111", ':' to "000010000010000", '$' to "011110010011110",
        '>' to "100010001010100", '_' to "000000000000111",
        'A' to "010101111101101", 'B' to "110101110101110", 'C' to "011100100100011", 'D' to "110101101101110",
        'E' to "111100110100111", 'F' to "111100110100100", 'G' to "011100101101011", 'H' to "101101111101101",
        'I' to "111010010010111", 'J' to "001001001101010", 'K' to "101101110101101", 'L' to "100100100100111",
        'M' to "101111111101101", 'N' to "110101101101101", 'O' to "010101101101010", 'P' to "110101110100100",
        'Q' to "010101101111011", 'R' to "110101110101101", 'S' to "011100010001110", 'T' to "111010010010010",
        'U' to "101101101101111", 'V' to "101101101101010", 'W' to "101101111111101", 'X' to "101101010101101",
        'Y' to "101101010010010", 'Z' to "111001010100111",
        '-' to "000000111000000", '.' to "000000000000010", ',' to "000000000010100", '/' to "001001010100100",
        '!' to "010010010000010", '?' to "110001010000010", '(' to "001010010010001", ')' to "100010010010100",
        '+' to "000010111010000",
    )
}
