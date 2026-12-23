package io.github.efrul.ozersheli.cli

import io.github.efrul.ozersheli.nlu.NluConfig
import io.github.efrul.ozersheli.nlu.learned.AddedLearner
import io.github.efrul.ozersheli.nlu.learned.LearnedTools
import io.github.efrul.ozersheli.nlu.learned.LearningLine
import io.github.efrul.ozersheli.nlu.learned.ToolNet
import io.github.efrul.ozersheli.skills.MADE_REQUESTS_ADDED
import io.github.efrul.ozersheli.skills.learningLines
import java.nio.file.Path

/**
 * `ozer bench --added DIR`: how well a skill is understood that the network never learned (docs/nlu/learned-layer.md §6).
 * Each tool of the packs in DIR is added by itself to the network of `--learned`, as a phone adds it, and is asked for in
 * the words of the requests in DIR. Only the learned layer is asked, and not the rules. It is a report and no gate: a
 * network that is learned again gives a point or two more or less.
 */
internal class AddedBench(private val env: CommandEnv, private val dir: Path) {
    /** One tool: whether the network has its topic, and what part of its [requests] it is the first guess or an offer for. */
    private class Understood(
        val tool: String,
        val hasTopic: Boolean,
        val requests: Int,
        val first: Double,
        val offered: Double,
    )

    private val config = NluConfig()

    fun run(): Int {
        val project = env.project
        val (net, lines) = project.network() ?: throw UsageException("bench --added needs --learned DIR")
        val registry = project.registry(project.loadPacks(listOf(dir)), categories = null, project.lexicon())
        val packs = registry.learningLines(MADE_REQUESTS_ADDED).groupBy { it.tool }
        val asked = BenchData.load(dir).filter { it.tool != null }.groupBy({ it.tool!! }, { it.text })
        val where = env.workspace.display(dir)
        asked.keys.firstOrNull { it !in packs }?.let { throw CliFailure("$where: no pack here has '$it'") }
        packs.keys.firstOrNull { it in net.tools }?.let { throw CliFailure("$where: the network already knows '$it'") }
        val found = asked.entries.toList().parallelStream()
            .map { (tool, said) -> understood(net, lines, packs.getValue(tool), tool, said) }.toList()

        val out = env.console.out
        val requests = found.sumOf { it.requests }
        out.println("Added skills, one at a time ($where): ${found.size}, asked for in $requests requests")
        for ((hasTopic, skills) in found.groupBy { it.hasTopic }.toSortedMap(reverseOrder())) {
            val topic = if (hasTopic) "the network knows their topic" else "new to the network"
            out.println("  $topic, ${skills.size}: ${shares(skills)}")
            if (!env.args.flag("verbose")) continue
            for (skill in skills.sortedBy { it.offered }) {
                out.println("    ${skill.tool.padEnd(TOOL_WIDTH)} ${shares(listOf(skill))} of ${skill.requests}")
            }
        }
        return ExitCode.OK
    }

    private fun understood(
        net: ToolNet,
        lines: List<LearningLine>,
        pack: List<LearningLine>,
        tool: String,
        requests: List<String>,
    ): Understood {
        val added = AddedLearner().learn(net, lines, pack)
        val layer = LearnedTools(net, added)
        val guesses = requests.map(layer::guess)
        fun share(count: Int) = PERCENT * count / requests.size
        return Understood(
            tool,
            hasTopic = added.topics.single().isNotEmpty(),
            requests = requests.size,
            first = share(guesses.count { it.tools.firstOrNull()?.toolId == tool }),
            offered = share(guesses.count { tool in config.offers(emptyList(), it) }),
        )
    }

    /** The mean over [skills]: one that is asked for a lot counts as any other. */
    private fun shares(skills: List<Understood>): String {
        val first = percent(skills.map { it.first }.average())
        val offered = percent(skills.map { it.offered }.average())
        return "first guess $first, offered $offered"
    }

    private companion object {
        const val PERCENT = 100.0
        const val TOOL_WIDTH = 16
    }
}
