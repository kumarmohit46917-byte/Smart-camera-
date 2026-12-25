package com.aismartcamera.coach.ai

import com.aismartcamera.coach.data.PhotoMode
import com.aismartcamera.coach.data.QualityMetrics
import com.aismartcamera.coach.data.SceneSuggestion
import com.google.mlkit.vision.label.ImageLabel

/**
 * Maps on-device ML Kit ImageLabeler results (400+ bundled labels) to the
 * app's [PhotoMode] categories. Zero network access required.
 */
object SceneClassifier {

    private const val MIN_CONFIDENCE = 0.58f

    private val documentKeywords = setOf(
        "document", "paper", "text", "handwriting", "notebook", "receipt",
        "book", "page", "newspaper", "magazine", "flyer", "brochure",
        "letter", "envelope", "font", "writing", "calligraphy", "script",
        "publication", "menu", "paper product", "stationery", "printing"
    )

    private val foodKeywords = setOf(
        "food", "dish", "cuisine", "meal", "fruit", "vegetable", "dessert",
        "cake", "pizza", "burger", "coffee", "tea", "drink", "beverage",
        "fast food", "snack", "bread", "baked goods", "pastry", "soup",
        "salad", "pasta", "rice", "noodle", "sushi", "breakfast", "lunch",
        "dinner", "brunch", "plate", "bowl", "cup", "tableware", "ingredient",
        "recipe", "produce", "juice", "smoothie", "ice cream", "chocolate",
        "cookie", "pie", "sandwich", "curry", "spices", "kitchenware"
    )

    private val petKeywords = setOf(
        "dog", "cat", "puppy", "kitten", "pet", "animal", "bird", "mammal",
        "wildlife", "rabbit", "bunny", "hamster", "horse", "cow", "goat",
        "sheep", "turtle", "fish", "rodent", "canine", "feline", "paw",
        "whiskers", "snout", "fur", "feather", "beak", "tail", "deer",
        "monkey", "squirrel", "frog", "lizard", "butterfly", "insect"
    )

    private val natureKeywords = setOf(
        "flower", "plant", "tree", "leaf", "grass", "forest", "garden",
        "petal", "blossom", "rose", "botanical", "jungle", "bush", "branch",
        "flora", "houseplant", "succulent", "fern", "herb", "moss", "twig",
        "wood", "trunk", "bloom", "wildflower", "daisy", "sunflower", "lotus"
    )

    private val landscapeKeywords = setOf(
        "landscape", "mountain", "sky", "cloud", "sunset", "sunrise",
        "beach", "ocean", "sea", "lake", "river", "waterfall", "valley",
        "hill", "field", "horizon", "desert", "canyon", "meadow", "dusk",
        "dawn", "countryside", "scenery", "wilderness", "shore", "coast",
        "cliff", "plain", "farmland", "afterglow", "aurora"
    )

    private val architectureKeywords = setOf(
        "building", "architecture", "house", "skyscraper", "tower", "temple",
        "church", "mosque", "bridge", "monument", "facade", "castle",
        "palace", "stadium", "street", "alley", "city", "urban", "cityscape",
        "arch", "column", "pillar", "dome", "roof", "balcony", "staircase",
        "corridor", "hallway", "gate", "fort", "statue", "landmark", "brick"
    )

    private val nightKeywords = setOf(
        "night", "nighttime", "darkness", "midnight", "fireworks", "bonfire",
        "campfire", "candle", "streetlight", "neon", "lamp", "lantern",
        "moon", "star", "galaxy", "astrophotography", "lightning"
    )

    private val productKeywords = setOf(
        "shoe", "sneaker", "boot", "watch", "perfume", "bottle", "bag",
        "handbag", "backpack", "cosmetics", "lipstick", "jewelry", "ring",
        "necklace", "bracelet", "sunglasses", "eyewear", "glasses", "phone",
        "mobile phone", "smartphone", "laptop", "computer", "camera", "lens",
        "gadget", "electronics", "headphones", "speaker", "box", "packaging",
        "jar", "can", "toy", "tool", "wallet", "belt", "cap", "hat"
    )

    private val macroKeywords = setOf(
        "macro", "dew", "droplet", "pollen", "stamen", "bee", "ladybug",
        "beetle", "ant", "spider", "caterpillar", "close-up"
    )

    /**
     * Returns the highest-priority [SceneSuggestion] matching a [PhotoMode],
     * or `null` if no label reaches [MIN_CONFIDENCE] or maps to a scene.
     */
    fun classify(
        labels: List<ImageLabel>,
        quality: QualityMetrics,
        isFrontCamera: Boolean,
        faceCount: Int = 0
    ): SceneSuggestion? {
        if (isFrontCamera) {
            return if (faceCount >= 2) {
                SceneSuggestion(PhotoMode.GROUP, "Group Selfie", 0.9f)
            } else if (faceCount == 1) {
                SceneSuggestion(PhotoMode.SELFIE, "Selfie", 0.9f)
            } else {
                null
            }
        }

        // Accumulate best match per PhotoMode
        val modeScores = mutableMapOf<PhotoMode, Pair<Float, String>>()

        fun record(mode: PhotoMode, label: ImageLabel) {
            val current = modeScores[mode]
            if (current == null || label.confidence > current.first) {
                modeScores[mode] = label.confidence to label.text
            }
        }

        for (label in labels) {
            if (label.confidence < MIN_CONFIDENCE) continue
            val text = label.text.lowercase().trim()

            when {
                matchesAny(text, documentKeywords) -> record(PhotoMode.DOCUMENT, label)
                matchesAny(text, foodKeywords) -> record(PhotoMode.FOOD, label)
                matchesAny(text, petKeywords) -> record(PhotoMode.PET, label)
                matchesAny(text, macroKeywords) -> record(PhotoMode.MACRO, label)
                matchesAny(text, nightKeywords) -> record(PhotoMode.NIGHT, label)
                matchesAny(text, productKeywords) -> record(PhotoMode.PRODUCT, label)
                matchesAny(text, architectureKeywords) -> record(PhotoMode.ARCHITECTURE, label)
                matchesAny(text, natureKeywords) -> record(PhotoMode.NATURE, label)
                matchesAny(text, landscapeKeywords) -> record(PhotoMode.LANDSCAPE, label)
            }
        }

        // If very dark and no strong specific subject, suggest NIGHT
        if (modeScores.isEmpty() && quality.isLowLight && quality.meanLuminance < 42f) {
            return SceneSuggestion(PhotoMode.NIGHT, "Low Light", 0.72f)
        }

        // Priority tie-break: specific subjects beat broad scenes when scores are close
        val priorityOrder = listOf(
            PhotoMode.DOCUMENT,
            PhotoMode.FOOD,
            PhotoMode.PET,
            PhotoMode.MACRO,
            PhotoMode.PRODUCT,
            PhotoMode.ARCHITECTURE,
            PhotoMode.NATURE,
            PhotoMode.LANDSCAPE,
            PhotoMode.NIGHT
        )

        val best = modeScores.entries.maxWithOrNull { a, b ->
            val scoreDiff = a.value.first - b.value.first
            when {
                kotlin.math.abs(scoreDiff) > 0.10f -> scoreDiff.compareTo(0f)
                else -> priorityOrder.indexOf(b.key).compareTo(priorityOrder.indexOf(a.key))
            }
        }

        return best?.let { (mode, pair) ->
            SceneSuggestion(mode = mode, label = pair.second, confidence = pair.first)
        }
    }

    private fun matchesAny(text: String, keywords: Set<String>): Boolean {
        if (text in keywords) return true
        return keywords.any { kw -> kw.length >= 4 && text.contains(kw) }
    }
}
