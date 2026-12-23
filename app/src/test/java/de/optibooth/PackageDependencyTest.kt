package de.optibooth

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Layering of the top-level packages under `de.optibooth`, checked on the sources:
 * imports plus fully qualified references in code (comments and strings are ignored).
 *
 * 1. No cycles between top-level packages (camera, render, storage, share, ui, …).
 * 2. `androidx.compose` only in `ui/` and [MainActivity].
 * 3. `ui` is used only by `ui/` itself and [MainActivity].
 */
class PackageDependencyTest {

    private data class Ref(val file: String, val target: String)

    private class Source(val path: String, val pkg: String, val refs: List<Ref>) {
        /** Top-level package below the app package; files directly in it form "app". */
        val top: String get() = topOf(pkg)
        val isEntryPoint: Boolean get() = path == "MainActivity.kt"
    }

    private val sources: List<Source> by lazy { scan() }

    @Test
    fun noCyclesBetweenTopLevelPackages() {
        val edges = sortedMapOf<String, MutableMap<String, MutableList<Ref>>>()
        for (src in sources) {
            for (ref in src.refs) {
                if (!ref.target.startsWith("$APP.")) continue
                val to = topOf(ref.target.packagePart())
                if (to == src.top) continue
                edges.getOrPut(src.top) { sortedMapOf() }.getOrPut(to) { mutableListOf() } += ref
            }
        }
        val cycles = stronglyConnected(edges.mapValues { it.value.keys })
        val problems = cycles.map { scc ->
            // Fewest references first: the odd edge out is usually the one to cut.
            val evidence = scc.flatMap { from ->
                edges[from].orEmpty().filterKeys { it in scc }.map { (to, refs) -> Triple(from, to, refs) }
            }.sortedWith(compareBy({ it.third.size }, { it.first }, { it.second })).map { (from, to, refs) ->
                "  $from -> $to: " + refs.take(3).joinToString("; ") { "${it.file} uses ${it.target}" } +
                    if (refs.size > 3) " (+${refs.size - 3} more)" else ""
            }
            "Package cycle between ${scc.sorted()} (rule: no cycles between top-level packages). " +
                "Move the shared type into the lower package or depend on an interface there. " +
                "Edges in the cycle, fewest references first:\n" + evidence.joinToString("\n")
        }
        assertTrue(problems.joinToString("\n\n"), problems.isEmpty())
    }

    @Test
    fun composeOnlyInUi() {
        val problems = sources.filter { it.top != "ui" && !it.isEntryPoint }.flatMap { src ->
            src.refs.filter { it.target.startsWith("androidx.compose.") }.map {
                "${it.file} imports ${it.target} (rule: androidx.compose only in ui/ and MainActivity). " +
                    "Use platform/plain types, move the Compose part to ui/, or list an immutable model " +
                    "in app/compose-stability.conf instead of annotating it."
            }
        }
        assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }

    @Test
    fun uiIsOnlyUsedByUi() {
        val problems = sources.filter { it.top != "ui" && !it.isEntryPoint }.flatMap { src ->
            src.refs.filter { it.target.startsWith("$APP.ui.") }.map {
                "${it.file} uses ${it.target} (rule: only ui/ and MainActivity may depend on ui/). " +
                    "Move the type out of ui/ or pass a callback/interface in."
            }
        }
        assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }

    private fun scan(): List<Source> {
        val root = listOf("src/main/java", "app/src/main/java").map { File(it, APP.replace('.', '/')) }
            .firstOrNull { it.isDirectory }
            ?: error("main sources not found from ${File(".").absolutePath} (run the test from the app module)")
        val result = root.walkTopDown().filter { it.isFile && it.extension == "kt" }.map { file ->
            val path = file.relativeTo(root).invariantSeparatorsPath
            val text = file.readText()
            val pkg = PACKAGE.find(text)?.groupValues?.get(1).orEmpty()
            val code = stripCommentsAndStrings(text)
            val refs = mutableListOf<Ref>()
            IMPORT.findAll(code).forEach { refs += Ref(path, it.groupValues[1]) }
            val body = code.lines()
                .filterNot { it.trimStart().startsWith("import ") || it.trimStart().startsWith("package ") }
                .joinToString("\n")
            QUALIFIED.findAll(body).forEach { refs += Ref(path, it.value) }
            Source(path, pkg, refs.filterNot { it.target.isGenerated() })
        }.toList()
        assertTrue("only ${result.size} source files found under $root", result.size > 50)
        return result
    }

    private companion object {
        const val APP = "de.optibooth"
        val PACKAGE = Regex("""^package\s+([\w.]+)""", RegexOption.MULTILINE)
        val IMPORT = Regex("""^import\s+([\w.]+)""", RegexOption.MULTILINE)
        val QUALIFIED = Regex("""\b(?:de\.optibooth|androidx\.compose)(?:\.\w+)+""")

        fun topOf(pkg: String): String =
            if (pkg == APP) "app" else pkg.removePrefix("$APP.").substringBefore('.')

        /** `a.b.Foo.Bar.baz` → `a.b` (first capitalised segment starts the class). */
        fun String.packagePart(): String {
            val parts = split('.')
            val i = parts.indexOfFirst { it.firstOrNull()?.isUpperCase() == true }
            return if (i < 0) this else parts.take(i).joinToString(".")
        }

        /** Build-generated classes in the app package (resources, build config). */
        fun String.isGenerated(): Boolean = this == "$APP.R" || startsWith("$APP.R.") || this == "$APP.BuildConfig"

        fun stripCommentsAndStrings(s: String): String {
            val out = StringBuilder(s.length)
            var i = 0
            var depth = 0 // nested block comments
            while (i < s.length) {
                val c = s[i]
                val next = if (i + 1 < s.length) s[i + 1] else '\u0000'
                when {
                    depth > 0 && c == '*' && next == '/' -> { depth--; i += 2 }
                    c == '/' && next == '*' -> { depth++; i += 2 }
                    depth > 0 -> { if (c == '\n') out.append('\n'); i++ }
                    c == '/' && next == '/' -> { while (i < s.length && s[i] != '\n') i++ }
                    s.startsWith("\"\"\"", i) -> {
                        val end = s.indexOf("\"\"\"", i + 3).let { if (it < 0) s.length else it + 3 }
                        s.substring(i, end).count { it == '\n' }.let { repeat(it) { out.append('\n') } }
                        out.append("\"\"")
                        i = end
                    }
                    c == '"' || c == '\'' -> {
                        var j = i + 1
                        while (j < s.length && s[j] != c && s[j] != '\n') j += if (s[j] == '\\') 2 else 1
                        out.append(c).append(c)
                        i = j + 1
                    }
                    else -> { out.append(c); i++ }
                }
            }
            return out.toString()
        }

        /** Tarjan: components with more than one package are cycles. */
        fun stronglyConnected(graph: Map<String, Set<String>>): List<Set<String>> {
            val index = mutableMapOf<String, Int>()
            val low = mutableMapOf<String, Int>()
            val stack = ArrayDeque<String>()
            val onStack = mutableSetOf<String>()
            val result = mutableListOf<Set<String>>()
            var counter = 0
            fun visit(v: String) {
                index[v] = counter; low[v] = counter; counter++
                stack.addLast(v); onStack += v
                for (w in graph[v].orEmpty()) {
                    if (w !in index) {
                        visit(w); low[v] = minOf(low.getValue(v), low.getValue(w))
                    } else if (w in onStack) {
                        low[v] = minOf(low.getValue(v), index.getValue(w))
                    }
                }
                if (low[v] == index[v]) {
                    val scc = mutableSetOf<String>()
                    do {
                        val w = stack.removeLast(); onStack -= w; scc += w
                    } while (w != v)
                    if (scc.size > 1) result += scc
                }
            }
            (graph.keys + graph.values.flatten()).sorted().forEach { if (it !in index) visit(it) }
            return result
        }
    }
}
