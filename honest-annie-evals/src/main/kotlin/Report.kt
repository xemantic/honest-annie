/*
 * honest-annie - A recursive harness for cognizers acting through Kotlin scripts
 * Copyright (C) 2026  Kazimierz Pogoda / Xemantic
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.xemantic.annie.evals

import com.xemantic.annie.unaryPlus
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.nio.file.Path
import kotlin.io.path.Path
import kotlin.io.path.name
import kotlin.io.path.relativeTo
import kotlin.system.exitProcess

/**
 * What a [check] found in the runs of an eval, each the tree of a root cogitation: the [findings] by the name of the run,
 * only of the runs it found anything in, among the [runs] it was applied to.
 */
class Checked(val check: Check, val runs: Int, val findings: Map<String, List<String>>)

/**
 * Applies the [checks] to the root cogitations recorded within the [dir], e.g. the directory of a run of an eval,
 * each named after the first directory of its path within, e.g. the task and the repeat.
 */
fun report(dir: Path, checks: List<Check> = com.xemantic.annie.evals.checks): List<Checked> {
    val roots = recordedRoots(dir).map { (if (it.dir == dir) dir else it.dir.relativeTo(dir)).first().name to it }
    return checks.map { check ->
        Checked(check, roots.size, roots.map { [name, root] -> name to check.find(root) }.filter { it.second.isNotEmpty() }
            .groupBy({ it.first }, { it.second }).mapValues { it.value.flatten() })
    }
}

/** These checks as a table of the rates, one line per check, followed by the runs it found anything in. */
fun List<Checked>.described(): String {
    val width = maxOfOrNull { it.check.name.length } ?: 0
    return buildString {
        this@described.forEach { checked ->
            +"  ${checked.check.name.padEnd(width)}  ${checked.findings.size} of ${checked.runs} runs, ${checked.findings.values.sumOf { it.size }} finding(s)"
            +(if (checked.findings.isEmpty()) "\n" else ": ${checked.findings.keys.joinToString()}\n")
        }
    }
}

/** These checks as JSON, read by the reports of the evals: by the name of each check, the `runs` it was applied to, and its `findings` by run. */
fun List<Checked>.json(): String = buildJsonObject {
    forEach { checked ->
        put(checked.check.name, buildJsonObject {
            put("description", checked.check.description)
            put("runs", checked.runs)
            put("findings", buildJsonObject {
                checked.findings.forEach { [run, findings] -> put(run, JsonArray(findings.map(::JsonPrimitive))) }
            })
        })
    }
}.toString()

/**
 * Reports the [checks] of the run of an eval recorded in the directory given as the first argument, as a table,
 * or as JSON when followed by `--json`, exiting with 2 when no cogitation is recorded there in a form it reads.
 */
fun main(args: Array<String>) {
    val dir = Path(args.firstOrNull() ?: error("Give the directory of a run"))
    val checked = report(dir)
    if (checked.firstOrNull()?.runs == 0) {
        System.err.println("No cogitation recorded with its $COGITATION_FILE within $dir")
        exitProcess(2)
    }
    println(if ("--json" in args) checked.json() else "checks of how the cogitations of ${checked.first().runs} run(s) unfolded:\n${checked.described()}")
}
