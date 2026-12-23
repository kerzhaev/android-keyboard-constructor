/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.constructor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.URLDecoder

// =====================================================================================
// The constants of the criterion
// =====================================================================================

/** The tree of the tests. */
private const val TEST_TREE = "src/test"

/** The constructor of the file of the platform. */
private const val FILE_CONSTRUCTOR = "File"

/** The name of the operation that flattens a collection of collections. */
private const val FLAT_MAP = "flatMap"

/** The operations that read the content of a file. */
private val READING_OPERATIONS = setOf(
    "readText",
    "readLines",
    "readBytes",
    "readString",
    "readAllBytes",
    "readAllLines",
    "useLines",
    "inputStream",
)

/** The operations that enumerate the files of a directory. */
private val DIRECTORY_OPERATIONS = setOf(
    "walkTopDown",
    "walkBottomUp",
    "walk",
    "listFiles",
    "listFilesOrNull",
)

/** The operations that give a text, not a path. */
private val PATH_OPERATIONS = setOf(
    "relativeTo",
    "path",
    "name",
    "extension",
    "parentFile",
    "absoluteFile",
    "canonicalFile",
)

/** The operations that keep the elements of a collection. */
private val COLLECTION_OPERATIONS = setOf(
    "filter",
    "map",
    "toList",
    "toSet",
    "sorted",
    "distinct",
    "take",
    "first",
    "last",
    "asSequence",
    "flatMap",
)

/** The operations that add elements to a collection. */
private val ADD_OPERATIONS = setOf("add", "addAll", "plus", "plusAssign")

/** The calls that build a collection of values out of their arguments. */
private val COLLECTION_FACTORIES = setOf(
    "listOf",
    "setOf",
    "mutableListOf",
    "mutableSetOf",
    "arrayOf",
    "arrayListOf",
    "listOfNotNull",
    "sequenceOf",
    "mapOf",
    "mutableMapOf",
    "hashMapOf",
    "linkedMapOf",
    "emptyList",
    "emptySet",
)

/** The roots of the implementation of the product, the ones of the clause. */
private val IMPLEMENTATION_ROOTS = listOf("java/src", "native")

/** The extensions of the files of the implementation. */
private val CODE_EXTENSIONS = setOf(
    "kt", "java", "h", "hpp", "c", "cc", "cpp", "cxx", "m", "mm",
)

/** The depth of the recursion of the evaluation. */
private const val MAX_DEPTH = 6

/** The eight files of the clause. */
private val EXPECTED_FILES = listOf(
    "src/test/java/org/futo/inputmethod/constructor/LegacyAutocorrectThresholdKeyTest.kt",
    "src/test/java/org/futo/inputmethod/constructor/AutocorrectThresholdMigrationTest.kt",
    "src/test/java/org/futo/inputmethod/latin/uix/settings/pages/AdvancedParametersThresholdKeyTest.kt",
    "src/test/java/org/futo/inputmethod/constructor/ProviderLogPrefixTest.kt",
    "src/test/java/org/futo/inputmethod/latin/engine/policy/PolicyParamsTest.kt",
    "src/test/java/org/futo/inputmethod/latin/engine/policy/PolicyOptionsContractTest.kt",
    "src/test/java/org/futo/inputmethod/constructor/ScreenTextsTest.kt",
    "src/test/java/org/futo/inputmethod/constructor/AcceptanceSuiteTest.kt",
)

/** The number of the proofs of every file of the clause: 4 + 3 + 2 + 1 + 1 + 7 + 2 + 1. */
private val EXPECTED_PROOFS_BY_FILE = mapOf(
    "src/test/java/org/futo/inputmethod/constructor/LegacyAutocorrectThresholdKeyTest.kt" to 4,
    "src/test/java/org/futo/inputmethod/constructor/AutocorrectThresholdMigrationTest.kt" to 3,
    "src/test/java/org/futo/inputmethod/latin/uix/settings/pages/AdvancedParametersThresholdKeyTest.kt" to 2,
    "src/test/java/org/futo/inputmethod/constructor/ProviderLogPrefixTest.kt" to 1,
    "src/test/java/org/futo/inputmethod/latin/engine/policy/PolicyParamsTest.kt" to 1,
    "src/test/java/org/futo/inputmethod/latin/engine/policy/PolicyOptionsContractTest.kt" to 7,
    "src/test/java/org/futo/inputmethod/constructor/ScreenTextsTest.kt" to 2,
    "src/test/java/org/futo/inputmethod/constructor/AcceptanceSuiteTest.kt" to 1,
)

/** The number of the proofs of the structure of the whole tree of the tests. */
private const val EXPECTED_NUMBER_OF_PROOFS = 21

// =====================================================================================
// The readers of a file of the implementation
// =====================================================================================

/**
 * The way a reader of a file of the implementation builds the path of the file it reads.
 */
private enum class ReaderKind {

    /** The arguments are the parent of the file and the file itself. */
    PARENT_AND_CHILD,

    /** The arguments are the components of the path of the file. */
    COMPONENTS,

    /** The first argument is the file that the operation reads. */
    STATIC,

    /** The first argument is the file that the stream is over. */
    STREAM,
}

/**
 * The calls of the JDK that read a file of the implementation, with the way they build
 * the path of the file.
 *
 * The names are the QUALIFIED names of the calls, and they are matched WHOLE: the name of
 * a reader is never a PREFIX of the name of the call. A class whose name only STARTS with
 * the name of a reader ("Files", "FileSystem", "FileInputStream" used as a name and not as
 * a reader) is therefore never taken for a reader: a recognition by a prefix would be a
 * defect.
 */
private val READERS: Map<String, ReaderKind> = mapOf(
    // The constructor of the platform: the arguments are the parent and the file.
    "File" to ReaderKind.PARENT_AND_CHILD,
    "java.io.File" to ReaderKind.PARENT_AND_CHILD,
    // The constructor of a path: the arguments are the components of the path.
    "Path" to ReaderKind.COMPONENTS,
    "kotlin.io.path.Path" to ReaderKind.COMPONENTS,
    "Path.of" to ReaderKind.COMPONENTS,
    "java.nio.file.Path.of" to ReaderKind.COMPONENTS,
    "Paths.get" to ReaderKind.COMPONENTS,
    "java.nio.file.Paths.get" to ReaderKind.COMPONENTS,
    // The static operations that read the content of a file.
    "Files.readAllBytes" to ReaderKind.STATIC,
    "java.nio.file.Files.readAllBytes" to ReaderKind.STATIC,
    "Files.readString" to ReaderKind.STATIC,
    "java.nio.file.Files.readString" to ReaderKind.STATIC,
    "Files.readAllLines" to ReaderKind.STATIC,
    "java.nio.file.Files.readAllLines" to ReaderKind.STATIC,
    // The streams that are over a file.
    "Files.newInputStream" to ReaderKind.STREAM,
    "java.nio.file.Files.newInputStream" to ReaderKind.STREAM,
    "FileInputStream" to ReaderKind.STREAM,
    "java.io.FileInputStream" to ReaderKind.STREAM,
)

/**
 * A reader of a file of the implementation that stands at a place of the file.
 *
 * @param name the qualified name of the class of the reader.
 * @param kind the way the arguments of the call build the path of the file.
 * @param open the place of the bracket that opens the arguments of the call.
 * @param close the place after the bracket that closes them.
 */
private class ReaderMatch(
    val name: String,
    val kind: ReaderKind,
    val open: Int,
    val close: Int,
)

/**
 * A SYNTHETIC file of the tree of the tests.
 *
 * The source of the file is composed by the test itself: the tree of the implementation is
 * never read by the probes of the forms of a reader.
 */
private class SyntheticProbe(val source: String)

/** The path of a file of the implementation, used by the probes of the forms of a reader. */
private const val PROBE_FILE =
    "java/src/org/futo/inputmethod/latin/engine/ProviderSettings.kt"

/** The path of the synthetic file of the probes of the forms of a reader. */
private const val SYNTHETIC_PROBE_PATH =
    "src/test/java/org/futo/inputmethod/constructor/SyntheticProbe.kt"

// =====================================================================================
// The places of the tree
// =====================================================================================

/**
 * A place of the tree of the repository that a read may apply to.
 *
 * @param path the path of the place, relative to the root of the repository.
 * @param exact true when the value is the file of that exact path, false when the value is
 *        a file that is SOMEWHERE under that path (the files of a directory).
 */
private data class Place(val path: String, val exact: Boolean)

/**
 * Whether a place is a file of the implementation of the product.
 *
 * The roots are the ones of the clause: the sources of the product (the root "java/src")
 * and the native code (the root "native"). A file of another kind (a document, a resource,
 * a configuration
 * of the product) is not a file of the implementation, even when it stands under the same
 * root.
 */
private fun isImplementation(place: Place): Boolean {
    val underRoot = IMPLEMENTATION_ROOTS.any { root ->
        place.path == root || place.path.startsWith(root + "/")
    }
    if (!underRoot) return false
    // The files of a directory: the directory stands under a root of the implementation.
    if (!place.exact) return true
    val name = place.path.substringAfterLast('/')
    val extension = name.substringAfterLast('.', "")
    return extension in CODE_EXTENSIONS
}

/** The path of a place, with slashes and without its "./". */
private fun normalizePath(path: String): String =
    path.replace('\\', '/').removePrefix("./")

/** The join of two paths, the second one under the first one. */
private fun joinPaths(parent: String, child: String): String {
    if (parent.isEmpty()) return child
    if (child.isEmpty()) return parent
    return parent.trimEnd('/') + "/" + child.trimStart('/')
}

// =====================================================================================
// The root of the repository
// =====================================================================================

/** The root of the repository, the one the sources of the product live in. */
private fun repoRoot(): File {
    val starts = listOf(File("").absoluteFile, codeLocation())
    for (start in starts) {
        var directory: File? = start
        while (directory != null) {
            if (File(directory, "java/src").isDirectory && File(directory, TEST_TREE).isDirectory) {
                return directory
            }
            directory = directory.parentFile
        }
    }
    throw AssertionError("the root of the repository was not found")
}

/** The place of the classes of the test, the directory of the build of the tree. */
private fun codeLocation(): File? = try {
    val location = M3SourceReadingProofsTest::class.java.protectionDomain?.codeSource?.location
    if (location == null) null else File(URLDecoder.decode(location.path, "UTF-8"))
} catch (e: Exception) {
    null
}

// =====================================================================================
// The syntax of the tree of the tests
// =====================================================================================

/** A fragment of the code: a piece of the masked file, with its place. */
private class Fragment(val text: String, val position: Int)

/** A literal of the file: its place and its value. */
private class Literal(val start: Int, val end: Int, val value: String)

/** The body of a lambda: its parameter and its code. */
private class Lambda(val parameter: String?, val body: Fragment)

/** One step of a chain of calls. */
private class Step(val name: String, val args: List<Fragment>, val lambda: Lambda?)

/**
 * A chain of calls: the base, the steps and the text of the chain.
 *
 * @param base the name that the chain stands on.
 * @param reader the kind of the reader when the chain IS a reader of a file, null when it
 *        is the ordinary form (a base and its steps).
 */
private class Chain(
    val base: String,
    val baseArgs: List<Fragment>,
    val hasBaseCall: Boolean,
    val steps: List<Step>,
    val text: String,
    val start: Int,
    val end: Int,
    val reader: ReaderKind? = null,
)

/** A function of the file. */
private class Fun(
    val name: String,
    val params: List<String>,
    val bodyStart: Int,
    val bodyEnd: Int,
    val isTest: Boolean,
    val expressionBody: Boolean,
    val locals: Map<String, List<Fragment>>,
)

/**
 * The masked form of a file: the comments and the contents of the literals are blanked, so
 * that the structure of the code is the only thing that the scan of the code sees.
 */
private fun maskedOf(text: String): String {
    val out = CharArray(text.length) { ' ' }
    var position = 0
    while (position < text.length) {
        val c = text[position]
        when {
            c == '/' && position + 1 < text.length && text[position + 1] == '/' -> {
                while (position < text.length && text[position] != '\n') position++
            }
            c == '/' && position + 1 < text.length && text[position + 1] == '*' -> {
                var end = position + 2
                var depth = 1
                while (end < text.length && depth > 0) {
                    if (text.startsWith("/*", end)) {
                        depth++
                        end += 2
                    } else if (text.startsWith("*/", end)) {
                        depth--
                        end += 2
                    } else {
                        end++
                    }
                }
                position = end
            }
            c == '"' -> {
                val end = endOfLiteral(text, position)
                val raw = text.startsWith("\"\"\"", position)
                val from = if (raw) position + 3 else position + 1
                val to = if (raw) {
                    if (end - 3 >= from) end - 3 else from
                } else {
                    if (end - 1 >= from) end - 1 else from
                }
                for (index in from until to) out[index] = ' '
                out[position] = '"'
                if (to < text.length) out[to] = '"'
                position = end
            }
            c == '\'' -> {
                val end = endOfCharLiteral(text, position)
                for (index in position + 1 until end - 1) out[index] = ' '
                out[position] = '\''
                if (end - 1 > position) out[end - 1] = '\''
                position = end
            }
            else -> {
                out[position] = c
                position++
            }
        }
    }
    return String(out)
}

/** The place after the literal that stands at the given place. */
private fun endOfLiteral(text: String, start: Int): Int {
    if (text.startsWith("\"\"\"", start)) {
        val close = text.indexOf("\"\"\"", start + 3)
        return if (close < 0) text.length else close + 3
    }
    var position = start + 1
    while (position < text.length) {
        val c = text[position]
        if (c == '\\') {
            position += 2
            continue
        }
        if (c == '"') return position + 1
        if (c == '\n') return position
        position++
    }
    return text.length
}

/** The place after the character literal that stands at the given place. */
private fun endOfCharLiteral(text: String, start: Int): Int {
    var position = start + 1
    if (position < text.length && text[position] == '\\') position += 2 else position++
    if (position < text.length && text[position] == '\'') position++
    return position
}

/** The value of the literal that stands at the given place of the file. */
private fun literalValueAt(literals: List<Literal>, position: Int): String? {
    for (literal in literals) {
        if (literal.start == position) return literal.value
    }
    return null
}

/** The literals of a file: their place and their value. */
private fun literalsOf(text: String): List<Literal> {
    val literals = mutableListOf<Literal>()
    var position = 0
    while (position < text.length) {
        val c = text[position]
        when {
            c == '/' && position + 1 < text.length && text[position + 1] == '/' -> {
                while (position < text.length && text[position] != '\n') position++
            }
            c == '/' && position + 1 < text.length && text[position + 1] == '*' -> {
                var end = position + 2
                var depth = 1
                while (end < text.length && depth > 0) {
                    if (text.startsWith("/*", end)) {
                        depth++
                        end += 2
                    } else if (text.startsWith("*/", end)) {
                        depth--
                        end += 2
                    } else {
                        end++
                    }
                }
                position = end
            }
            c == '"' -> {
                val end = endOfLiteral(text, position)
                val raw = text.startsWith("\"\"\"", position)
                val from = if (raw) position + 3 else position + 1
                val to = if (raw) {
                    if (end - 3 >= from) end - 3 else from
                } else {
                    if (end - 1 >= from) end - 1 else from
                }
                literals.add(Literal(position, end, text.substring(from, to)))
                position = end
            }
            c == '\'' -> position = endOfCharLiteral(text, position)
            else -> position++
        }
    }
    return literals
}

/**
 * The functions of a file: their name, their parameters and their body.
 *
 * @param masked the masked form of the file.
 * @param readers the readers of the file, with the place of their call.
 */
private fun functionsOf(masked: String, readers: Map<Int, ReaderMatch>): List<Fun> {
    val functions = mutableListOf<Fun>()
    val pattern = Regex("\\bfun\\s+(\\w+)\\s*\\(")
    for (match in pattern.findAll(masked)) {
        val name = match.groupValues[1]
        val open = match.range.last
        val close = matchBalanced(masked, open)
        val params = parametersOf(masked.substring(open + 1, (close - 1).coerceAtLeast(open + 1)))

        var position = close
        while (position < masked.length && masked[position].isWhitespace()) position++
        // The type of the result, when the function declares one.
        if (position < masked.length && masked[position] == ':') {
            while (position < masked.length && masked[position] != '=' && masked[position] != '{') {
                position++
            }
        }
        var expressionBody = false
        var bodyStart = position
        var bodyEnd = position
        if (position < masked.length && masked[position] == '{') {
            bodyEnd = matchBalanced(masked, position)
        } else if (position < masked.length && masked[position] == '=') {
            expressionBody = true
            bodyStart = position + 1
            while (bodyStart < masked.length && masked[bodyStart].isWhitespace()) bodyStart++
            bodyEnd = endOfExpression(masked, bodyStart)
        }
        val before = masked.substring(0, match.range.first).trimEnd()
        functions.add(
            Fun(
                name,
                params,
                bodyStart,
                bodyEnd,
                before.endsWith("@Test"),
                expressionBody,
                localsOf(masked, bodyStart, bodyEnd, readers),
            )
        )
    }
    return functions
}

/** The names of the parameters of a function. */
private fun parametersOf(text: String): List<String> {
    val params = mutableListOf<String>()
    for (fragment in splitArguments(text, 0, text.length)) {
        val name = fragment.text.substringBefore(':').trim()
        if (name.isNotEmpty() && name.all { it.isLetterOrDigit() || it == '_' }) {
            params.add(name)
        }
    }
    return params
}

/**
 * The local bindings of a body: the declarations and the loops.
 *
 * @param masked the masked form of the file.
 * @param from the place of the beginning of the body.
 * @param to the place of the end of the body.
 * @param readers the readers of the file, with the place of their call.
 */
private fun localsOf(
    masked: String,
    from: Int,
    to: Int,
    readers: Map<Int, ReaderMatch>,
): Map<String, List<Fragment>> {
    val locals = mutableMapOf<String, MutableList<Fragment>>()
    val declarations = Regex("\\b(?:val|var)\\s+(\\w+)\\s*(?::[^=\\n]*)?=")
    for (match in declarations.findAll(masked, from)) {
        if (match.range.last >= to) continue
        var position = match.range.last + 1
        while (position < to && masked[position].isWhitespace()) position++
        if (position < to && masked[position] == '"') {
            // The binding holds a literal: it is a path of its own.
            val end = endOfLiteral(masked, position)
            locals.getOrPut(match.groupValues[1]) { mutableListOf() }
                .add(Fragment(masked.substring(position, end), position))
            continue
        }
        val chain = parseChain(masked, position, readers) ?: continue
        locals.getOrPut(match.groupValues[1]) { mutableListOf() }
            .add(Fragment(masked.substring(chain.start, chain.end), chain.start))
    }
    val loops = Regex("\\bfor\\s*\\(\\s*(\\w+)\\s+in\\s+")
    for (match in loops.findAll(masked, from)) {
        if (match.range.last >= to) continue
        var position = match.range.last + 1
        while (position < to && masked[position].isWhitespace()) position++
        val chain = parseChain(masked, position, readers) ?: continue
        locals.getOrPut(match.groupValues[1]) { mutableListOf() }
            .add(Fragment(masked.substring(chain.start, chain.end), chain.start))
    }
    // The collection that is filled afterwards holds the elements that are added to it.
    val additions = Regex("\\b(\\w+)\\.(?:add|addAll|plus|plusAssign)\\s*\\(")
    for (match in additions.findAll(masked, from)) {
        if (match.range.last >= to) continue
        var position = match.range.last + 1
        while (position < to && masked[position].isWhitespace()) position++
        val chain = parseChain(masked, position, readers) ?: continue
        locals.getOrPut(match.groupValues[1]) { mutableListOf() }
            .add(Fragment(masked.substring(chain.start, chain.end), chain.start))
    }
    return locals
}

/** The place after the expression that stands at the given place. */
private fun endOfExpression(masked: String, start: Int): Int {
    var position = start
    var depth = 0
    while (position < masked.length) {
        val c = masked[position]
        if (c == '(' || c == '[' || c == '{') depth++
        if (c == ')' || c == ']' || c == '}') {
            if (depth == 0) break
            depth--
        }
        if (c == '\n' && depth == 0) break
        position++
    }
    return position
}

/** The place after the group of brackets that opens at the given place. */
private fun matchBalanced(masked: String, open: Int): Int {
    var depth = 0
    var position = open
    while (position < masked.length) {
        val c = masked[position]
        if (c == '(' || c == '[' || c == '{') depth++
        if (c == ')' || c == ']' || c == '}') {
            depth--
            if (depth == 0) return position + 1
        }
        position++
    }
    return masked.length
}

/** The arguments of a call, with their place in the file. */
private fun splitArguments(masked: String, from: Int, to: Int): List<Fragment> {
    val args = mutableListOf<Fragment>()
    var depth = 0
    var start = from
    var position = from
    while (position < to) {
        val c = masked[position]
        if (c == '(' || c == '[' || c == '{') depth++
        if (c == ')' || c == ']' || c == '}') depth--
        if (c == ',' && depth == 0) {
            args.add(Fragment(masked.substring(start, position), start))
            start = position + 1
        }
        position++
    }
    if (start < to) {
        args.add(Fragment(masked.substring(start, to), start))
    }
    return args.map { fragment ->
        var position = fragment.position
        while (position < fragment.position + fragment.text.length && masked[position].isWhitespace()) {
            position++
        }
        Fragment(fragment.text.trim(), position)
    }
}

/**
 * The chain of calls that stands at the given place of the file.
 *
 * The chain is either a READER of a file (a known call of the JDK, under its QUALIFIED
 * name) or the ordinary form: a base and its steps.
 *
 * @param masked the masked form of the file.
 * @param start the place of the chain.
 * @param readers the readers of the file, with the place of their call.
 */
private fun parseChain(
    masked: String,
    start: Int,
    readers: Map<Int, ReaderMatch>,
): Chain? {
    var position = start
    while (position < masked.length && masked[position].isWhitespace()) position++
    if (position >= masked.length || !isIdentStart(masked[position])) return null

    // A reader of a file: the name of the chain is one of the known readers. The reader is
    // looked for BEFORE the base, because the base of "java.io.File(...)" is only "java".
    val reader = readers[start]
    var base: String
    var baseArgs: List<Fragment>
    var hasBaseCall: Boolean
    if (reader != null) {
        base = reader.name
        baseArgs = splitArguments(
            masked,
            reader.open + 1,
            (reader.close - 1).coerceAtLeast(reader.open + 1),
        )
        hasBaseCall = true
        position = reader.close
    } else {
        val nameStart = position
        while (position < masked.length && isIdentPart(masked[position])) position++
        base = masked.substring(nameStart, position)

        baseArgs = emptyList()
        hasBaseCall = false
        var cursor = position
        while (cursor < masked.length && masked[cursor].isWhitespace()) cursor++
        if (cursor < masked.length && masked[cursor] == '(') {
            val close = matchBalanced(masked, cursor)
            baseArgs = splitArguments(masked, cursor + 1, (close - 1).coerceAtLeast(cursor + 1))
            hasBaseCall = true
            position = close
        }
    }

    // The steps of the chain: a name that follows a dot, with its arguments and its lambda.
    val steps = mutableListOf<Step>()
    while (true) {
        var cursor = position
        while (cursor < masked.length && masked[cursor].isWhitespace()) cursor++
        if (cursor + 1 >= masked.length || masked[cursor] != '.' || !isIdentStart(masked[cursor + 1])) {
            break
        }
        var nameAt = cursor + 1
        while (nameAt < masked.length && isIdentPart(masked[nameAt])) nameAt++
        val stepName = masked.substring(cursor + 1, nameAt)
        var args = emptyList<Fragment>()
        var lambda: Lambda? = null
        var after = nameAt
        var look = nameAt
        while (look < masked.length && masked[look].isWhitespace()) look++
        if (look < masked.length && masked[look] == '(') {
            val close = matchBalanced(masked, look)
            args = splitArguments(masked, look + 1, (close - 1).coerceAtLeast(look + 1))
            after = close
            look = after
            while (look < masked.length && masked[look].isWhitespace()) look++
        }
        if (look < masked.length && masked[look] == '{') {
            val close = matchBalanced(masked, look)
            lambda = lambdaOf(masked, look + 1, (close - 1).coerceAtLeast(look + 1))
            after = close
        }
        steps.add(Step(stepName, args, lambda))
        position = after
    }

    return Chain(
        base,
        baseArgs,
        hasBaseCall,
        steps,
        masked.substring(start, position),
        start,
        position,
        reader?.kind,
    )
}

/**
 * The readers of a file of the implementation that the file holds, with the place of the
 * call of every one of them.
 *
 * The scan of the readers is made ONCE for the file: the chain of calls looks the reader
 * up in the map, and it does not look for it again at every chain of the file.
 *
 * @param masked the masked form of the file.
 */
private fun readersOf(masked: String): Map<Int, ReaderMatch> {
    val readers = mutableMapOf<Int, ReaderMatch>()
    var position = 0
    while (position < masked.length) {
        val c = masked[position]
        if (isIdentStart(c) && (position == 0 || !isIdentPart(masked[position - 1]))) {
            val reader = readerAt(masked, position)
            if (reader != null) {
                readers[position] = reader
                // The call is consumed: the scan goes on after it.
                position = reader.close
                continue
            }
        }
        position++
    }
    return readers
}

/**
 * The reader of a file of the implementation whose call stands at the given place.
 *
 * The name of the call is the WHOLE qualified name of the call: the name of a reader is
 * never a PREFIX of the name of the call. A class whose name only starts with the name of
 * a reader ("Files", "FileSystem", "FileInputStream" used as a name and not as a reader)
 * is therefore never a reader.
 *
 * @param masked the masked form of the file.
 * @param start the place of the call.
 */
private fun readerAt(masked: String, start: Int): ReaderMatch? {
    // The qualified name of the call: the dotted run that stands at the place.
    var position = start
    val name = StringBuilder()
    while (true) {
        val nameStart = position
        while (position < masked.length && isIdentPart(masked[position])) position++
        if (position == nameStart) return null
        if (name.isNotEmpty()) name.append('.')
        name.append(masked, nameStart, position)
        var look = position
        while (look < masked.length && masked[look].isWhitespace()) look++
        if (look >= masked.length || masked[look] != '.' || look + 1 >= masked.length ||
            !isIdentStart(masked[look + 1])
        ) break
        position = look + 1
    }
    val qualified = name.toString()
    val kind = READERS[qualified] ?: return null
    // The reader is a CALL: the arguments of the call build the path of the file.
    var look = position
    while (look < masked.length && masked[look].isWhitespace()) look++
    if (look >= masked.length || masked[look] != '(') return null
    return ReaderMatch(qualified, kind, look, matchBalanced(masked, look))
}

/** The lambda of a call: its parameter and its body. */
private fun lambdaOf(masked: String, from: Int, to: Int): Lambda {
    var position = from
    var depth = 0
    while (position < to) {
        val c = masked[position]
        if (c == '(' || c == '[' || c == '{') depth++
        if (c == ')' || c == ']' || c == '}') depth--
        if (depth == 0 && c == '-' && position + 1 < to && masked[position + 1] == '>') break
        position++
    }
    if (position < to) {
        var name = masked.substring(from, position).trim()
        if (name.startsWith("(") && name.endsWith(")")) {
            name = name.substring(1, name.length - 1).trim()
        }
        var bodyAt = position + 2
        while (bodyAt < to && masked[bodyAt].isWhitespace()) bodyAt++
        val parameter = if (name.isEmpty()) null else name
        return Lambda(parameter, Fragment(masked.substring(bodyAt, to), bodyAt))
    }
    return Lambda(null, Fragment(masked.substring(from, to), from))
}

/** Whether the first character of a name. */
private fun isIdentStart(c: Char): Boolean = c.isLetter() || c == '_' || c == '$'

/** Whether a character may stand inside a name. */
private fun isIdentPart(c: Char): Boolean = c.isLetterOrDigit() || c == '_' || c == '$'

// =====================================================================================
// The guard
// =====================================================================================

/**
 * The list of the proofs of the STRUCTURE is closed.
 *
 * CONTRACT-FROZEN. See docs/parallel/contracts.md, the section "The exception of the proofs of
 * the STRUCTURE".
 *
 * The clause declares that a test that reads the TEXT of a file of the implementation is NOT a
 * proof of a behaviour but a proof of the STRUCTURE, and it names EXACTLY EIGHT files of the
 * tree of the tests that do so. The list is CLOSED: a NEW test that reads the source of the
 * implementation is forbidden, and one of the eight that STOPS reading the source breaks the
 * clause as well.
 *
 * The list was MEASURED: the six files of the first measurement (22.12.2026) were incomplete,
 * and the review RV21 found the two files that were already in the tree and read the header of
 * the licence of the sources ("ScreenTextsTest" and "AcceptanceSuiteTest"). The number of the
 * proofs is therefore 4 + 3 + 2 + 1 + 1 + 7 + 2 + 1 = 21, and not 18.
 *
 * This test is the guard of the clause. It watches the tree of the tests and it holds the list
 * of the eight.
 *
 * THE FORMS OF A READER. A reader of the source may be written in ANY form, and the guard
 * recognises ALL of them: the constructor of the platform, qualified or not ("File(...)",
 * "java.io.File(...)"), the constructor of a path ("Path(...)", "Path.of(...)",
 * "kotlin.io.path.Path(...)"), the static operations of the JDK that read a file
 * ("Files.readAllBytes(...)", "Files.readString(...)", "Files.readAllLines(...)") and the
 * streams that are over a file ("FileInputStream(...)"). The name of the reader is matched
 * WHOLE: a class whose name only STARTS with the name of a reader ("Files", "FileSystem",
 * "FileInputStream" used as a name and not as a reader) is never taken for a reader.
 *
 * THE FORMS THAT ARE NOT A READ. A file that only NAMES a path of the implementation does not
 * read it, and a file that reads a DOCUMENT, a RESOURCE or a CONFIGURATION of the product
 * (the directories "docs", "java/assets" and "java/res") does not read the source either:
 * those prove what they read.
 *
 * THE GUARD READS THE TREE OF THE TESTS, NOT THE IMPLEMENTATION. That is not an exception
 * under the clause: the clause excludes the reads of the IMPLEMENTATION only, and it says so.
 * The eight files are not read by this test, and they are not touched by it.
 *
 * HOW A READ IS TOLD FROM A MENTION. The tree of the tests holds many paths of the
 * implementation that are NAMED and never read: the constant that marks the root of the
 * repository ("java/src/.../ModelPackageManifest.kt") is used by a dozen tests as a marker of
 * the root ("File(dir, PRODUCT_FILE).isFile"), and no one of them reads the file. A mention is
 * therefore NOT a read, and the guard must not confuse the two.
 *
 * The guard tells them apart by the FLOW OF THE PATH:
 *
 *  * a MENTION is a string literal that never reaches a reading operation. The guard resolves
 *    the path of every reading operation and looks at the path alone: a literal that is only
 *    used by "isFile", "isDirectory" or by an assertion never reaches a read;
 *  * a READ is a reading operation ("readText", "readLines", "readBytes", "useLines",
 *    "inputStream", ...) applied to a path that the test itself builds, directly or through a
 *    helper of its own file. The resolution follows the path through the local bindings of the
 *    file, through the arguments of the helpers and through the directories that are walked.
 *
 * The resolution of a path follows these rules:
 *
 *  * the arguments of the constructor of a file are the parent and the child; the child is
 *    the path of the file. The empty argument that a trailing comma leaves behind is not an
 *    argument, and the path must not be lost because of it;
 *  * when the parent cannot be resolved (the root of the repository is often built at runtime),
 *    the child alone is the path, relative to the root of the repository;
 *  * a directory that is walked gives a file that is SOMEWHERE under it, and every such file
 *    is a file of the implementation.
 *
 * A read of the TEXT of a file of the implementation is an exception, HOWEVER SHORT the read
 * is: the header of the licence is the first lines of the file, and it is the text of the file
 * all the same. A read that does not address the implementation (the documents of the tree, the
 * resources, the compiled classes) is not an exception, even when the scan that reads them
 * meets the sources of the product on the way.
 */
class M3SourceReadingProofsTest {

    // ------------------------------------------------------- the list is closed

    @Test
    fun theFilesThatReadTheSourceAreTheEightOfTheClause() {
        val scan = SCAN

        assertEquals(
            "the files of the tree of the tests that read the source of the implementation are " +
                "not the eight files of the clause of the contract" +
                "\nread: " + scan.readers.joinToString(", ") +
                "\nexpected: " + EXPECTED_FILES.joinToString(", "),
            EXPECTED_FILES.sorted(),
            scan.readers.sorted(),
        )
    }

    @Test
    fun everyFileOfTheClauseStillReadsTheSource() {
        val scan = SCAN

        val silent = EXPECTED_FILES.filter { it !in scan.readers }
        assertTrue(
            "these files of the clause do not read the source of the implementation any more: " +
                silent.joinToString(", "),
            silent.isEmpty(),
        )
    }

    @Test
    fun theNumberOfTheProofsIsTheOneOfTheClause() {
        val scan = SCAN

        assertEquals(
            "the number of the proofs of the structure of the tree of the tests is not the one " +
                "of the clause (4 + 3 + 2 + 1 + 1 + 7 + 2 + 1)",
            EXPECTED_NUMBER_OF_PROOFS,
            scan.numberOfProofs,
        )
        assertEquals(
            "the number of the proofs of every file of the clause is not the one of the clause" +
                "\nmeasured: " + scan.proofsByFile,
            EXPECTED_PROOFS_BY_FILE,
            scan.proofsByFile,
        )
    }

    // ===================================================================================
    // The forms of the reading that the guard recognises
    // ===================================================================================

    /**
     * The guard recognises a reader of the source in EVERY form.
     *
     * The forms are SYNTHETIC: the source of the file of the test is composed by the test
     * itself, and the guard never reads the tree of the implementation to prove what it
     * recognises.
     */
    @Test
    fun theGuardRecognisesAReaderOfTheSourceInEveryForm() {
        val forms = mapOf(
            "the bare constructor of the platform" to
                "val text = File(root, \"$PROBE_FILE\").readText()",
            "the qualified constructor of the platform" to
                "val text = java.io.File(root, \"$PROBE_FILE\").readText()",
            "the static operation that reads the bytes" to
                "val bytes = java.nio.file.Files.readAllBytes(" +
                    "File(root, \"$PROBE_FILE\").toPath())",
            "the static operation that reads the string" to
                "val text = Files.readString(File(root, \"$PROBE_FILE\").toPath())",
            "the qualified constructor of a path" to
                "val text = kotlin.io.path.Path(root, \"$PROBE_FILE\").readText()",
            "the static constructor of a path" to
                "val bytes = Path.of(root, \"$PROBE_FILE\").readBytes()",
            "the stream over a file" to
                "val bytes = java.io.FileInputStream(" +
                    "File(root, \"$PROBE_FILE\")).readBytes()",
        )
        for ((name, body) in forms) {
            assertEquals(
                "the guard does not recognise the reader of the source in the form of " + name,
                1,
                proofsOfASyntheticFile(body),
            )
        }
    }

    /**
     * The guard does not count a mention, a document and a name that only starts with the
     * name of a reader.
     *
     * The forms are SYNTHETIC, as the forms above.
     */
    @Test
    fun theGuardDoesNotCountAMentionNorADocumentNorANameOfAReader() {
        val forms = mapOf(
            "a path of the implementation that is only named" to
                "val file = File(root, \"$PROBE_FILE\")\nassertTrue(file.isFile)",
            "a document of the product" to
                "val text = File(root, \"docs/user-guide.md\").readText()",
            "a resource of the product" to
                "val text = File(root, \"java/assets/model-catalog.json\").readText()",
            "a class whose name only starts with the name of a reader" to
                "val system = java.nio.file.FileSystems.getDefault()\n" +
                    "val directory = Files.createTempDirectory(\"probe\")\n" +
                    "val stream: FileInputStream? = null",
        )
        for ((name, body) in forms) {
            assertEquals(
                "the guard counts as a read of the source the form of " + name,
                0,
                proofsOfASyntheticFile(body),
            )
        }
    }

    /**
     * The number of the proofs that read the source in a SYNTHETIC file of the tree of the
     * tests.
     *
     * The source is composed by the test itself: the guard never reads the tree of the
     * implementation to prove what it recognises.
     */
    private fun proofsOfASyntheticFile(body: String): Int {
        val source = "package org.futo.inputmethod.constructor\n" +
            "import org.junit.Assert.assertTrue\n" +
            "import org.junit.Test\n" +
            "class SyntheticProbe {\n" +
            "    @Test\n" +
            "    fun theProbeReadsTheSourceOfTheImplementation() {\n" +
            body + "\n" +
            "    }\n" +
            "}\n"
        return SyntheticProbe(source).proofsThatReadTheSource()
    }

    /**
     * The number of the proofs of the SYNTHETIC file that read the source of the
     * implementation.
     *
     * The function has a RECEIVER on purpose. The scanner of the tree of the tests knows the
     * functions of a file by their NAME, and a function that has a receiver is not one of
     * them. The scan of a synthetic file must not be followed by the scan of the tree of the
     * tests: the guard would follow its own counting into itself, and the scan of the tree
     * would grow without end.
     */
    private fun SyntheticProbe.proofsThatReadTheSource(): Int {
        val scan = FileScan.ofText(source, SYNTHETIC_PROBE_PATH)
        return scan.numberOfProofsThatReadTheSource()
    }

    // ===================================================================================
    // The scan of the tree of the tests
    // ===================================================================================

    /**
     * The result of the scan of the tree of the tests.
     *
     * @param readers the paths, relative to the root of the repository, of the files of the
     *        tests that read the source of the implementation.
     * @param proofsByFile the number of the proofs that read the source, for every file that
     *        holds at least one.
     */
    private class Scan(
        val readers: List<String>,
        val proofsByFile: Map<String, Int>,
    ) {

        /** The number of the proofs of the structure of the whole tree of the tests. */
        val numberOfProofs: Int get() = proofsByFile.values.sum()

        companion object {

            /** The scan of the whole tree of the tests of the repository. */
            fun ofTheTreeOfTheTests(root: File): Scan {
                val readers = mutableListOf<String>()
                val proofs = mutableMapOf<String, Int>()

                for (file in testFilesOf(root)) {
                    val scan = FileScan.of(file, root)
                    val count = scan.numberOfProofsThatReadTheSource()
                    if (count > 0) {
                        readers.add(scan.relativePath)
                        proofs[scan.relativePath] = count
                    }
                }
                return Scan(readers.sorted(), proofs.toSortedMap())
            }

            /** The files of the tree of the tests, the whole tree. */
            private fun testFilesOf(root: File): List<File> {
                val directory = File(root, TEST_TREE)
                if (!directory.isDirectory) {
                    throw AssertionError("the tree of the tests is missing: " + TEST_TREE)
                }
                return directory.walkTopDown()
                    .filter { it.isFile && it.extension == "kt" }
                    .toList()
                    .sortedBy { it.path }
            }
        }
    }

    // ===================================================================================
    // The scan of ONE file of the tree of the tests
    // ===================================================================================

    /**
     * The scan of one file of the tree of the tests.
     *
     * The scan is STATIC: the file is read as a text and the path of every reading operation
     * is resolved. The file is never executed and the implementation is never read.
     */
    private class FileScan private constructor(
        val relativePath: String,
        private val masked: String,
        private val literals: List<Literal>,
        private val functions: List<Fun>,
        private val fileLocals: Map<String, Fragment>,
        private val templateConstants: Map<String, String>,
        private val readers: Map<Int, ReaderMatch>,
    ) {

        // ------------------------------------------------------ the result of the scan

        /** The number of the proofs of the file that read the source of the implementation. */
        fun numberOfProofsThatReadTheSource(): Int {
            var count = 0
            for (function in functions) {
                if (!function.isTest) continue
                if (hitsOfFunction(function, emptyList(), 0).hits.isNotEmpty()) {
                    count++
                }
            }
            return count
        }

        // ------------------------------------------------------ the evaluation of a chain

        /** The result of the evaluation of an expression: the places and the hits. */
        private class Result(val places: Set<Place>, val hits: Set<Place>)

        /**
         * The evaluation of a chain of calls.
         *
         * The evaluation follows the path: it resolves the place of the value of the chain and
         * it decides, at every reading operation, whether the value that is read is a file of
         * the implementation.
         */
        private fun evaluate(chain: Chain, context: Context, seen: Set<String>): Result {
            var places: Set<Place>
            var hits = emptySet<Place>()

            when {
                chain.reader != null -> {
                    // The chain IS a reader of a file: the kind of the reader tells how
                    // the arguments of the call build the path of the file.
                    val result = evaluateReader(chain.reader, chain.baseArgs, context, seen)
                    places = result.places
                    hits = hits + result.hits
                }
                chain.base == FILE_CONSTRUCTOR -> {
                    // The constructor of the platform, when it is not called as a reader.
                    val arguments = chain.baseArgs.map { evaluateFragment(it, context, seen) }
                    places = joinOfFile(chain.baseArgs, arguments)
                }
                chain.hasBaseCall -> {
                    val local = functionNamed(chain.base)
                    val arguments = chain.baseArgs.map { argument ->
                        evaluateFragment(argument, context, seen)
                    }
                    if (local != null) {
                        val result = hitsOfFunction(
                            local,
                            arguments.map { it.places },
                            context.depth + 1,
                        )
                        places = result.places
                        hits = hits + arguments.flatMap { it.hits } + result.hits
                    } else if (chain.base in COLLECTION_FACTORIES) {
                        // A factory of collections: the places it builds are the places of
                        // its arguments (the paths of a list, for example).
                        places = arguments.flatMap { it.places }.toSet()
                        hits = hits + arguments.flatMap { it.hits }
                    } else {
                        // Any other call builds a value that is not a path of the tree.
                        places = emptySet()
                        hits = hits + arguments.flatMap { it.hits }
                    }
                }
                else -> places = resolveName(chain.base, context, seen)
            }

            for (step in chain.steps) {
                if (step.name in READING_OPERATIONS) {
                    // The value that is read is the value of the chain up to this step. The
                    // read may be short (the first lines of the file): it is the text of the
                    // file all the same.
                    hits = hits + places.filter { isImplementation(it) }
                    // A read gives a text, not a path.
                    places = emptySet()
                }

                // The arguments and the lambda of the step may hold a read of their own.
                for (argument in step.args) {
                    hits = hits + evaluateFragment(argument, context, seen).hits
                }
                val lambda = step.lambda
                if (lambda != null) {
                    val result = evaluateLambda(lambda, places, context, seen)
                    hits = hits + result.hits
                    if (step.name == FLAT_MAP) {
                        places = result.places
                    }
                }

                when {
                    step.name in DIRECTORY_OPERATIONS ->
                        // The files of the directory are read, not the directory itself.
                        places = places.map { Place(it.path, exact = false) }.toSet()
                    step.name in PATH_OPERATIONS ->
                        // The result is a text, not a path.
                        places = emptySet()
                    step.name in ADD_OPERATIONS ->
                        for (argument in step.args) {
                            places = places + evaluateFragment(argument, context, seen).places
                        }
                    else -> {
                        val local = functionNamed(step.name)
                        if (local != null) {
                            val arguments = step.args.map { argument ->
                                evaluateFragment(argument, context, seen).places
                            }
                            val result = hitsOfFunction(local, arguments, context.depth + 1)
                            places = result.places
                            hits = hits + result.hits
                        }
                    }
                }
            }
            return Result(places, hits)
        }

        /**
         * The evaluation of a reader of a file of the implementation.
         *
         * @param kind the kind of the reader.
         * @param args the arguments of the call of the reader.
         * @param context the context of the evaluation.
         * @param seen the names that are being resolved, to stop the recursion.
         */
        private fun evaluateReader(
            kind: ReaderKind,
            args: List<Fragment>,
            context: Context,
            seen: Set<String>,
        ): Result {
            // The arguments are evaluated ONCE: the path of the file is built out of them.
            val arguments = args.map { argument -> evaluateFragment(argument, context, seen) }
            val hits = arguments.flatMap { it.hits }.toSet()
            return when (kind) {
                ReaderKind.PARENT_AND_CHILD ->
                    // The constructor of a file: the arguments are the parent and the file.
                    Result(joinOfFile(args, arguments), emptySet())
                ReaderKind.COMPONENTS ->
                    // The constructor of a path: the arguments are the components.
                    Result(joinOfComponents(args, arguments), emptySet())
                ReaderKind.STATIC -> {
                    // A static operation: it reads the file of its first argument.
                    val read = arguments.firstOrNull()
                    Result(
                        emptySet(),
                        hits + (read?.places?.filter { isImplementation(it) } ?: emptySet()),
                    )
                }
                ReaderKind.STREAM -> {
                    // A stream: it is over the file of its first argument, and the value of
                    // the stream is the file itself. The stream is not a read by itself: the
                    // read of the stream is.
                    Result(arguments.firstOrNull()?.places ?: emptySet(), hits)
                }
            }
        }

        /**
         * The places of a chain that builds a file with the constructor of the platform.
         *
         * @param args the arguments of the call.
         * @param arguments the result of the evaluation of every argument.
         */
        private fun joinOfFile(
            args: List<Fragment>,
            arguments: List<Result>,
        ): Set<Place> {
            // The call may end with a comma: the empty argument that it leaves behind is
            // not an argument, and the path must not be lost because of it.
            val meaningful = args.mapIndexedNotNull { index, fragment ->
                if (fragment.text.isBlank()) null else index
            }
            if (meaningful.isEmpty()) return emptySet()
            val parent = if (meaningful.size >= 2) {
                arguments[meaningful[0]].places
            } else {
                emptySet()
            }
            val child = arguments[meaningful[meaningful.size - 1]].places
            // The parent is often a path that the test builds at runtime (the root of the
            // repository): when it cannot be resolved, the child alone is the path,
            // relative to the root of the repository.
            if (parent.isEmpty()) return child
            val joined = mutableSetOf<Place>()
            for (p in parent) {
                for (c in child) {
                    joined.add(Place(joinPaths(p.path, c.path), c.exact))
                }
            }
            return joined
        }

        /**
         * The places of a chain that builds a path out of its arguments.
         *
         * The arguments are the components of the path. The first one is often a path that
         * the test builds at runtime (the root of the repository): when it cannot be
         * resolved, the last one alone is the path.
         */
        private fun joinOfComponents(
            args: List<Fragment>,
            arguments: List<Result>,
        ): Set<Place> {
            val parts = mutableListOf<Set<Place>>()
            for (index in args.indices) {
                if (args[index].text.isBlank()) continue
                val places = arguments[index].places
                if (places.isNotEmpty()) parts.add(places)
            }
            if (parts.isEmpty()) return emptySet()
            var joined = parts.first()
            for (part in parts.drop(1)) {
                val next = mutableSetOf<Place>()
                for (parent in joined) {
                    for (child in part) {
                        next.add(Place(joinPaths(parent.path, child.path), child.exact))
                    }
                }
                joined = next
            }
            return joined
        }

        /** The evaluation of a fragment of the code: a literal, a chain or a name. */
        private fun evaluateFragment(
            fragment: Fragment,
            context: Context,
            seen: Set<String>,
        ): Result {
            val text = fragment.text.trim()
            if (text.isEmpty()) return Result(emptySet(), emptySet())
            if (text.startsWith("\"")) {
                val value = literalValueAt(literals, fragment.position)
                    ?: return Result(emptySet(), emptySet())
                val resolved = resolveTemplate(value) ?: return Result(emptySet(), emptySet())
                if (resolved.isEmpty()) return Result(emptySet(), emptySet())
                return Result(setOf(Place(normalizePath(resolved), exact = true)), emptySet())
            }
            // The fragment may start with a sign ("!hasSpdxHeader(file)"): every chain of
            // the fragment is examined, and the first one gives the value of the fragment.
            var places = emptySet<Place>()
            var hits = emptySet<Place>()
            var first = true
            val from = fragment.position
            val to = fragment.position + fragment.text.length
            for (chain in chainsIn(from, to)) {
                val result = evaluate(chain, context, seen)
                hits = hits + result.hits
                if (first) {
                    places = result.places
                    first = false
                }
            }
            return Result(places, hits)
        }

        /** The evaluation of the body of a lambda, with its parameter bound. */
        private fun evaluateLambda(
            lambda: Lambda,
            receiver: Set<Place>,
            context: Context,
            seen: Set<String>,
        ): Result {
            val bound = if (lambda.parameter == null) {
                // The implicit parameter of a lambda: "it" is the element of the collection.
                Context(
                    context.function,
                    context.args,
                    context.extra + ("it" to receiver),
                    context.depth,
                )
            } else {
                Context(
                    context.function,
                    context.args,
                    context.extra + (lambda.parameter to receiver),
                    context.depth,
                )
            }
            return evaluateFragment(lambda.body, bound, seen)
        }

        /** The evaluation of a function of the file, with the places of its arguments. */
        private fun hitsOfFunction(
            function: Fun,
            args: List<Set<Place>>,
            depth: Int,
        ): Result {
            if (depth > MAX_DEPTH) return Result(emptySet(), emptySet())
            val context = Context(function, args, emptyMap(), depth)
            var hits = emptySet<Place>()
            var places = emptySet<Place>()
            for (chain in chainsIn(function.bodyStart, function.bodyEnd)) {
                val result = evaluate(chain, context, emptySet())
                hits = hits + result.hits
            }
            for (returned in returnsOf(function)) {
                val result = evaluateFragment(returned, context, emptySet())
                hits = hits + result.hits
                places = places + result.places
            }
            return Result(places, hits)
        }

        /** The resolution of a name: a parameter, a local binding, a constant of the file. */
        private fun resolveName(name: String, context: Context, seen: Set<String>): Set<Place> {
            context.extra[name]?.let { return it }
            val function = context.function
            if (function != null) {
                val index = function.params.indexOf(name)
                if (index >= 0) {
                    return context.args.getOrNull(index) ?: emptySet()
                }
                if (name !in seen) {
                    val local = function.locals[name]
                    if (local != null) {
                        var bound = emptySet<Place>()
                        for (fragment in local) {
                            bound = bound + evaluateFragment(fragment, context, seen + name).places
                        }
                        return bound
                    }
                }
            }
            if (name !in seen) {
                val local = fileLocals[name]
                if (local != null) {
                    val outside = Context(null, emptyList(), emptyMap(), context.depth)
                    return evaluateFragment(local, outside, seen + name).places
                }
            }
            return emptySet()
        }

        /** The value of a template, when every name of it is known. */
        private fun resolveTemplate(value: String): String? {
            if (!value.contains('$')) return value
            var out = value
            val dollar = '$'.toString()
            for ((name, replacement) in templateConstants) {
                out = out.replace(dollar + name, replacement)
                out = out.replace(dollar + "{" + name + "}", replacement)
            }
            return if (out.contains('$')) null else out
        }

        /** The function of the file that carries the given name. */
        private fun functionNamed(name: String): Fun? {
            for (function in functions) {
                if (function.name == name) return function
            }
            return null
        }

        /** The chains of the code of the range of the file. */
        private fun chainsIn(from: Int, to: Int): List<Chain> {
            val chains = mutableListOf<Chain>()
            var position = from
            while (position < to) {
                val c = masked[position]
                if (isIdentStart(c) && (position == 0 || !isIdentPart(masked[position - 1]))) {
                    val chain = parseChain(masked, position, readers)
                    if (chain != null) {
                        chains.add(chain)
                        position = maxOf(chain.end, position + 1)
                        continue
                    }
                }
                position++
            }
            return chains
        }

        /** The expressions that a function returns. */
        private fun returnsOf(function: Fun): List<Fragment> {
            if (function.expressionBody) {
                return listOf(
                    Fragment(masked.substring(function.bodyStart, function.bodyEnd), function.bodyStart)
                )
            }
            val returned = mutableListOf<Fragment>()
            val pattern = Regex("\\breturn\\b")
            for (match in pattern.findAll(masked, function.bodyStart)) {
                if (match.range.last >= function.bodyEnd) continue
                var position = match.range.last + 1
                while (position < function.bodyEnd && masked[position].isWhitespace()) position++
                if (position >= function.bodyEnd) continue
                val chain = parseChain(masked, position, readers) ?: continue
                returned.add(Fragment(masked.substring(chain.start, chain.end), chain.start))
            }
            return returned
        }

        companion object {

            /** The scan of one file of the tree of the tests. */
            fun of(file: File, root: File): FileScan =
                ofText(file.readText(), file.relativeTo(root).path.replace('\\', '/'))

            /**
             * The scan of a text that stands for a file of the tree of the tests.
             *
             * The text is the SOURCE of a file: it is the instrument of the tests of the
             * scanner itself, which work on SYNTHETIC sources and never on the tree of the
             * implementation.
             */
            fun ofText(text: String, relativePath: String): FileScan {
                val masked = maskedOf(text)
                val literals = literalsOf(text)
                val readers = readersOf(masked)
                val functions = functionsOf(masked, readers)
                val fileLocals = fileLocalsOf(masked, functions, readers)
                val templateConstants = mutableMapOf<String, String>()
                for ((name, fragment) in fileLocals) {
                    val value = fragment.text.trim()
                    if (value.startsWith("\"")) {
                        val literal = literalValueAt(literals, fragment.position) ?: continue
                        templateConstants[name] = literal
                    }
                }
                return FileScan(
                    relativePath,
                    masked,
                    literals,
                    functions,
                    fileLocals,
                    templateConstants,
                    readers,
                )
            }

            /**
             * The bindings of the file that are NOT inside a function: the constants of the
             * companion objects and the constants of the file.
             */
            private fun fileLocalsOf(
                masked: String,
                functions: List<Fun>,
                readers: Map<Int, ReaderMatch>,
            ): Map<String, Fragment> {
                val locals = mutableMapOf<String, Fragment>()
                val pattern = Regex("\\b(?:const\\s+)?(?:val|var)\\s+(\\w+)\\s*(?::[^=\\n]*)?=")
                for (match in pattern.findAll(masked)) {
                    val name = match.groupValues[1]
                    val inside = functions.any {
                        match.range.first > it.bodyStart && match.range.first < it.bodyEnd
                    }
                    if (inside) continue
                    var position = match.range.last + 1
                    while (position < masked.length && masked[position].isWhitespace()) position++
                    if (position >= masked.length) continue
                    if (masked[position] == '"') {
                        // The binding holds a literal: it is a path of its own.
                        val end = endOfLiteral(masked, position)
                        locals[name] = Fragment(masked.substring(position, end), position)
                        continue
                    }
                    val chain = parseChain(masked, position, readers) ?: continue
                    locals[name] = Fragment(masked.substring(chain.start, chain.end), chain.start)
                }
                return locals
            }
        }
    }

    // ===================================================================================
    // The context of the evaluation
    // ===================================================================================

    /**
     * The context of the evaluation of an expression.
     *
     * @param function the function the expression belongs to.
     * @param args the places of the arguments of the function.
     * @param extra the places bound by the lambdas that are being evaluated.
     * @param depth the depth of the recursion.
     */
    private class Context(
        val function: Fun?,
        val args: List<Set<Place>>,
        val extra: Map<String, Set<Place>>,
        val depth: Int,
    )

    companion object {

        /** The scan of the tree of the tests: it is made once. */
        private val SCAN: Scan by lazy { Scan.ofTheTreeOfTheTests(repoRoot()) }
    }
}
