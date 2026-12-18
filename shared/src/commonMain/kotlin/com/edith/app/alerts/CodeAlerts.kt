package com.edith.app.alerts

/**
 * What the Code session on the PC can tell the phone while Edith is closed (C77, Remote Control; remote-03 part 4). Jarvis decides when each
 * happens; Edith only lists them, words them and lets the owner switch each on. [wire] is, after `code:`, the kind in the push
 * registration (Jarvis's `CODE_PUSH_KINDS`), and the labels follow the titles Jarvis's pushes carry.
 */
enum class CodeAlertKind(val wire: String, val label: String, val about: String, val defaultOn: Boolean) {
    Approval("approval", "Needs your approval", "The agent on the PC is waiting for you to approve a step.", true),
    Question("question", "Has a question", "The agent on the PC is asking you a question.", true),
    Done("done", "Finished", "The agent finished its turn on the PC.", false),
    Failed("failed", "Stopped with an error", "The agent's turn on the PC stopped with an error.", false),
    ;

    /** The kind as the push registration spells it. */
    val pushKind: String get() = "code:$wire"

    companion object {
        fun of(wire: String): CodeAlertKind? = entries.firstOrNull { it.wire == wire }

        /** The kinds that are on until the owner switches them off: an approval and a question wait for an answer now. */
        val defaults: Set<CodeAlertKind> = entries.filter { it.defaultOn }.toSet()
    }
}