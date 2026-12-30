// Copyright (C) 2026 Advanced Manager (Hamid Azizi)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.viewer.text

import android.text.Editable
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import java.util.Locale

/**
 * Capability 5 (additive): lightweight syntax highlighting for code/text
 * files opened in the built-in editor. Single-pass scanner handling line and
 * block comments, strings, numbers, keywords and type names. Very large
 * files are left uncolored to keep typing responsive.
 */
object CodeSyntaxHighlighter {
    private const val MAX_HIGHLIGHT_CHARS = 200_000

    private val COLOR_KEYWORD = 0xFF7B1FA2.toInt()
    private val COLOR_STRING = 0xFF2E7D32.toInt()
    private val COLOR_COMMENT = 0xFF78909C.toInt()
    private val COLOR_NUMBER = 0xFFE65100.toInt()
    private val COLOR_TYPE = 0xFF1565C0.toInt()

    private val CODE_EXTENSIONS = setOf(
        "kt", "kts", "java", "c", "h", "cpp", "cc", "cxx", "hpp", "cs", "js", "ts", "tsx", "jsx",
        "py", "rb", "php", "go", "rs", "swift", "scala", "sh", "bash", "zsh", "pl", "lua",
        "sql", "html", "htm", "xml", "css", "scss", "json", "yml", "yaml", "toml", "md",
        "vim", "r", "m", "mm", "dart", "ex", "exs", "erl", "hs", "clj", "groovy", "gradle",
        "ini", "conf", "properties", "env", "gitignore"
    )

    private val HASH_COMMENT_EXTENSIONS = setOf(
        "py", "rb", "sh", "bash", "zsh", "pl", "yml", "yaml", "toml", "r", "ini", "conf", "properties", "env"
    )

    private val KEYWORDS = setOf(
        "abstract", "as", "async", "await", "bool", "boolean", "break", "byte", "case", "catch",
        "char", "class", "const", "continue", "data", "def", "default", "delete", "defer", "do",
        "double", "else", "enum", "extends", "extern", "false", "final", "finally", "float", "for",
        "from", "fun", "func", "function", "goto", "if", "import", "in", "include", "interface",
        "internal", "is", "lambda", "let", "long", "module", "native", "new", "nil", "null",
        "object", "open", "operator", "out", "override", "package", "private", "protected",
        "public", "return", "sealed", "short", "signed", "sizeof", "static", "string", "struct",
        "super", "switch", "synchronized", "this", "throw", "throws", "transient", "true", "try",
        "type", "typedef", "typeof", "unsigned", "val", "var", "void", "volatile", "when", "while",
        "yield", "print", "println", "echo", "require", "namespace", "using", "int", "chan", "map",
        "range", "select", "go", "byte", "rune"
    )

    fun isCodeFile(fileName: String): Boolean {
        if (fileName == "Dockerfile" || fileName == "Makefile") return true
        return extensionOf(fileName) in CODE_EXTENSIONS
    }

    fun clear(editable: Editable) {
        editable.getSpans(0, editable.length, ForegroundColorSpan::class.java)
            .forEach { editable.removeSpan(it) }
    }

    fun applyTo(editable: Editable, fileName: String) {
        clear(editable)
        if (!isCodeFile(fileName) || editable.length > MAX_HIGHLIGHT_CHARS) return
        val text: CharSequence = editable
        val hashComments = extensionOf(fileName) in HASH_COMMENT_EXTENSIONS
        val length = text.length
        var index = 0
        while (index < length) {
            val current = text[index]
            when {
                current == '/' && index + 1 < length && text[index + 1] == '/' -> {
                    val end = endOfLine(text, index)
                    color(editable, index, end, COLOR_COMMENT)
                    index = end
                }

                current == '/' && index + 1 < length && text[index + 1] == '*' -> {
                    val close = text.indexOf("*/", index + 2)
                    val end = if (close < 0) length else close + 2
                    color(editable, index, end, COLOR_COMMENT)
                    index = end
                }

                hashComments && current == '#' -> {
                    val end = endOfLine(text, index)
                    color(editable, index, end, COLOR_COMMENT)
                    index = end
                }

                current == '"' || current == '\'' || current == '`' -> {
                    val end = endOfString(text, index, current)
                    color(editable, index, end, COLOR_STRING)
                    index = end
                }

                current.isLetter() || current == '_' || current == '$' -> {
                    var end = index + 1
                    while (end < length &&
                        (text[end].isLetterOrDigit() || text[end] == '_' || text[end] == '$')
                    ) {
                        end++
                    }
                    val word = text.subSequence(index, end).toString()
                    when {
                        word in KEYWORDS -> color(editable, index, end, COLOR_KEYWORD)
                        word.firstOrNull()?.isUpperCase() == true ->
                            color(editable, index, end, COLOR_TYPE)
                    }
                    index = end
                }

                current.isDigit() -> {
                    var end = index + 1
                    while (end < length &&
                        (text[end].isLetterOrDigit() || text[end] == '.' || text[end] == '_')
                    ) {
                        end++
                    }
                    color(editable, index, end, COLOR_NUMBER)
                    index = end
                }

                else -> index++
            }
        }
    }

    private fun color(editable: Editable, start: Int, end: Int, colorValue: Int) {
        if (end <= start) return
        editable.setSpan(
            ForegroundColorSpan(colorValue),
            start,
            end,
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )
    }

    private fun endOfLine(text: CharSequence, start: Int): Int {
        var index = start
        while (index < text.length && text[index] != '\n') index++
        return index
    }

    private fun endOfString(text: CharSequence, start: Int, quote: Char): Int {
        var index = start + 1
        while (index < text.length) {
            val current = text[index]
            if (quote != '`' && current == '\\') {
                index += 2
                continue
            }
            if (current == quote) return index + 1
            if (current == '\n' && quote != '`') return index
            index++
        }
        return text.length
    }

    private fun extensionOf(fileName: String): String =
        fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
}
