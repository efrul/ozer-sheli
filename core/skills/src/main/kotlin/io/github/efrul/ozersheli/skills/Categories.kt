package io.github.efrul.ozersheli.skills

import kotlinx.serialization.Serializable
import java.nio.file.Files
import java.nio.file.Path

/** Format identifier of `skills/categories.yaml`. */
const val CATEGORIES_FORMAT = "ozer-categories/1"

/**
 * A category of tools. The parent is implied by the `/` prefix: `communication/calls` → `communication`.
 *
 * @property icon a Material Symbols name (`alarm`, `forum`).
 */
@Serializable
data class Category(val id: String, val he: String, val en: String? = null, val icon: String? = null) {
    val parentId: String? get() = id.substringBeforeLast('/', "").ifEmpty { null }
    val depth: Int get() = id.count { it == '/' }
}

@Serializable
private data class CategoriesFile(val format: String, val categories: List<Category>)

/** The category tree, in display order (the order of the file). */
class CategoryTree(val categories: List<Category>) {
    private val byId = categories.associateBy { it.id }

    operator fun contains(id: String): Boolean = id in byId

    operator fun get(id: String): Category? = byId[id]

    val roots: List<Category> get() = categories.filter { it.parentId == null }

    fun parent(id: String): Category? = byId[id]?.parentId?.let { byId[it] }

    fun children(id: String): List<Category> = categories.filter { it.parentId == id }

    /** The category and all its ancestors, closest first. */
    fun lineage(id: String): List<Category> = generateSequence(byId[id]) { parent(it.id) }.toList()

    /** True when [id] is [ancestorId] or below it. */
    fun isWithin(id: String, ancestorId: String): Boolean = id == ancestorId || id.startsWith("$ancestorId/")

    /** Display position of [id] in the file, or `Int.MAX_VALUE`. */
    fun order(id: String): Int = categories.indexOfFirst { it.id == id }.let { if (it < 0) Int.MAX_VALUE else it }

    companion object {
        val EMPTY = CategoryTree(emptyList())
    }
}

/** Result of reading a categories file: the tree (null when unreadable) and the problems found. */
data class ParsedCategories(val tree: CategoryTree?, val issues: List<ValidationIssue>)

object CategoriesLoader {
    /** Reads `skills/categories.yaml` (YAML or JSON). */
    fun load(path: Path): ParsedCategories = parse(Files.readString(path), path.toString())

    fun parse(text: String, file: String = "categories.yaml"): ParsedCategories {
        val tree =
            try {
                if (file.endsWith(".json")) SourceTrees.parseJson(text) else SourceTrees.parseYaml(text)
            } catch (e: SourceFormatException) {
                return ParsedCategories(
                    null,
                    listOf(
                        ValidationIssue(
                            Severity.ERROR,
                            "schema",
                            e.message ?: "invalid file",
                            file = file,
                            line = e.line,
                        ),
                    ),
                )
            }
        val checked = SchemaChecker.check(tree.root, PackSchema.categoriesFile)
        val issues =
            checked.issues
                .map {
                    ValidationIssue(
                        Severity.ERROR,
                        "schema",
                        it.message,
                        it.path,
                        file = file,
                        line = tree.lineOf(it.path),
                    )
                }
                .toMutableList()
        if (!checked.isDecodable) return ParsedCategories(null, issues)
        val parsed = PackJson.decodeFromJsonElement(CategoriesFile.serializer(), checked.decodable!!)
        val seen = HashSet<String>()
        parsed.categories.forEachIndexed { i, category ->
            val path = JsonPath.ROOT.key("categories").index(i)
            if (!seen.add(category.id)) {
                issues +=
                    ValidationIssue(
                        Severity.ERROR,
                        "category",
                        "duplicate category '${category.id}'",
                        "$path.id",
                        file = file,
                        line = tree.lineOf(path.value),
                    )
            }
            val parent = category.parentId
            if (parent != null && parsed.categories.none { it.id == parent }) {
                issues +=
                    ValidationIssue(
                        Severity.ERROR,
                        "category",
                        "category '${category.id}' has no parent '$parent' in the file",
                        "$path.id",
                        file = file,
                        line = tree.lineOf(path.value),
                    )
            }
        }
        return ParsedCategories(CategoryTree(parsed.categories), issues)
    }
}
