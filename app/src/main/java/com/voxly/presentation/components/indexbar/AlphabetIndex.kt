package com.voxly.presentation.components.indexbar

/**
 * One label on the alphabetical index bar and the first item of the displayed list it
 * jumps to. [firstItemIndex] is null when the current list has no items under that label,
 * in which case the label is shown disabled.
 */
data class AlphabetEntry(
    val label: String,
    val firstItemIndex: Int?
)

/**
 * Immutable map between the displayed list's item order and the alphabetical index bar.
 *
 * Labels are derived from the same key that sorts the list, so every jump lands on the
 * matching block. The bar always shows the full set — digits under '0', letters A–Z and
 * '#' for everything else; labels without items stay disabled instead of disappearing,
 * which keeps the bar stable across lists.
 */
class AlphabetIndex private constructor(
    /** Entries in bar display order: 0, A→Z, '#' ascending; Z→A, 0, '#' descending. */
    val entries: List<AlphabetEntry>,
    /** Present sections ordered by their first item index, used to track the visible label. */
    private val sectionsInListOrder: List<AlphabetSection>
) {
    /** Whether the list contributed any section at all. */
    val hasContent: Boolean get() = sectionsInListOrder.isNotEmpty()

    /**
     * Label of the section that contains [itemIndex], or null when there is no content.
     *
     * Sections are keyed by their first item, so an item that sorts outside its label's
     * block still resolves to the last section starting at or before it.
     */
    fun labelForItem(itemIndex: Int): String? {
        if (itemIndex < 0) return null
        var result: String? = null
        for (section in sectionsInListOrder) {
            if (section.firstItemIndex > itemIndex) break
            result = section.label
        }
        return result
    }

    /** First item index for [label], or null when the label is disabled. */
    fun firstItemIndex(label: String): Int? =
        entries.firstOrNull { it.label == label }?.firstItemIndex

    private data class AlphabetSection(val label: String, val firstItemIndex: Int)

    companion object {
        /** Label for items that start with a digit. */
        const val DIGIT_LABEL = "0"

        /** Label for items that cannot be mapped to a letter or a digit. */
        const val OTHER_LABEL = "#"

        private val AscendingLabels: List<String> =
            listOf(DIGIT_LABEL) + ('A'..'Z').map(Char::toString) + OTHER_LABEL
        private val DescendingLabels: List<String> =
            ('Z' downTo 'A').map(Char::toString) + listOf(DIGIT_LABEL, OTHER_LABEL)

        /** An index with the full bar and every label disabled. */
        val Empty: AlphabetIndex = AlphabetIndex(
            entries = AscendingLabels.map { AlphabetEntry(it, null) },
            sectionsInListOrder = emptyList()
        )

        /**
         * Builds the index for [items] already arranged in display order.
         *
         * @param descending whether the list is sorted descending by name. The bar order
         * follows the list direction while '#' always stays last.
         * @param labelOf maps an item to its bucket: 'A'..'Z', a digit (folded to '0'),
         * or '#'.
         */
        fun <T> build(
            items: List<T>,
            descending: Boolean = false,
            labelOf: (T) -> Char
        ): AlphabetIndex {
            if (items.isEmpty()) return Empty

            val firstIndexByLabel = LinkedHashMap<Char, Int>()
            items.forEachIndexed { index, item ->
                val label = normalizeLabel(labelOf(item))
                if (label !in firstIndexByLabel) firstIndexByLabel[label] = index
            }

            val barOrder = if (descending) DescendingLabels else AscendingLabels
            val entries = barOrder.map { label ->
                val key = when (label) {
                    DIGIT_LABEL -> '0'
                    OTHER_LABEL -> '#'
                    else -> label[0]
                }
                AlphabetEntry(label, firstIndexByLabel[key])
            }
            val sections = firstIndexByLabel.entries
                .sortedBy { it.value }
                .map { (label, index) ->
                    val display = when (label) {
                        '0' -> DIGIT_LABEL
                        '#' -> OTHER_LABEL
                        else -> label.toString()
                    }
                    AlphabetSection(display, index)
                }
            return AlphabetIndex(entries, sections)
        }

        private fun normalizeLabel(label: Char): Char {
            val upper = label.uppercaseChar()
            return when {
                upper in 'A'..'Z' -> upper
                label.isDigit() -> '0'
                else -> '#'
            }
        }
    }
}
