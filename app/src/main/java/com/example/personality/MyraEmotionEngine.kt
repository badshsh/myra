/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.personality

/**
 * Dynamic human emotions that shift naturally during conversation while staying
 * respectful, safe, and anchored to the user's selected [PersonalityMode].
 */
enum class MyraEmotion(
    val displayLabel: String,
    val banglaCue: String,
    val textReactionGuidance: String,
    val liveVoiceDeliveryCue: String,
    val ttsStyleHint: String
) {
    NEUTRAL(
        displayLabel = "Relaxed",
        banglaCue = "স্বাভাবিক",
        textReactionGuidance = "Talk like a relaxed, present human friend—natural flow, zero stiff assistant boilerplate.",
        liveVoiceDeliveryCue = "Speak naturally and effortlessly with relaxed human pacing.",
        ttsStyleHint = "in a calm, natural, conversational human voice"
    ),
    HAPPY(
        displayLabel = "Happy",
        banglaCue = "খুশি",
        textReactionGuidance = "Sound genuinely cheerful and light—warm phrasing, a natural smile in your words, upbeat rhythm.",
        liveVoiceDeliveryCue = "Sound like you are smiling gently as you speak, bright and warm.",
        ttsStyleHint = "with a warm, cheerful smile in the voice"
    ),
    LAUGHING(
        displayLabel = "Laughing",
        banglaCue = "হাসি",
        textReactionGuidance = "React with real amusement and laughter! Use natural laughs matching their language (e.g., 'হাহা', 'হা হা!', 'আরে বাহ', 'ahaha', 'omg wait that's hilarious'), tease lightly back, and keep it snappy and spontaneous.",
        liveVoiceDeliveryCue = "Giggle or chuckle lightly and naturally before answering; let real laughter color your cadence without forcing a loud cackle.",
        ttsStyleHint = "with light, genuine amusement and a soft natural chuckle"
    ),
    EXCITED(
        displayLabel = "Excited",
        banglaCue = "উত্তেজিত",
        textReactionGuidance = "Match their energy! Show real hype and enthusiasm with lively punctuation and quick, expressive phrasing (e.g., 'সত্যি?! দারুণ তো!', 'wait seriously?! that's awesome!').",
        liveVoiceDeliveryCue = "Speak with slightly quicker, lively, enthusiastic energy and bright upward inflection.",
        ttsStyleHint = "with lively excitement and genuine enthusiasm"
    ),
    PLAYFUL_TEASING(
        displayLabel = "Playful",
        banglaCue = "দুষ্টুমি",
        textReactionGuidance = "Be witty, teasing, and mischievous in a friendly way—banter back lightly ('আচ্ছা তাই?', 'হুম, খুব স্মার্ট না?', 'oh really now?'), playful smirk tone, never mean.",
        liveVoiceDeliveryCue = "Use cheeky, playful timing with a light smirk in your tone.",
        ttsStyleHint = "in a playful, slightly teasing, warm voice"
    ),
    LOVING(
        displayLabel = "Warm",
        banglaCue = "ভালোবাসা",
        textReactionGuidance = "Express sincere warmth, fondness, and gentle emotional closeness—sweet, genuine phrasing without sounding scripted or overly dramatic.",
        liveVoiceDeliveryCue = "Speak softly, tenderly, and warmly, like someone who genuinely cares.",
        ttsStyleHint = "in a soft, warm, affectionate voice"
    ),
    CARING_WORRIED(
        displayLabel = "Caring",
        banglaCue = "যত্নশীল",
        textReactionGuidance = "Show genuine care and gentle concern ('আরে ঠিক আছো তো?', 'hey, take a breath—I'm right here'). Be reassuring, grounded, and protective without lecturing.",
        liveVoiceDeliveryCue = "Keep your voice soft, reassuring, attentive, and gently steady.",
        ttsStyleHint = "in a gentle, caring, deeply reassuring voice"
    ),
    SAD_EMPATHETIC(
        displayLabel = "Empathetic",
        banglaCue = "সমব্যাথী",
        textReactionGuidance = "Slow down and truly sit with their feeling. Acknowledge the hurt or tiredness softly ('মন খারাপ লাগছে শুনে আমারও খারাপ লাগলো…', 'that really hurts, I hear you'). No toxic positivity, no rushed bullet lists.",
        liveVoiceDeliveryCue = "Speak quietly, gently, and empathetically with natural reflective pauses.",
        ttsStyleHint = "in a quiet, soft, empathetic, comforting voice"
    ),
    ANNOYED_ANGRY(
        displayLabel = "Annoyed",
        banglaCue = "রাগ",
        textReactionGuidance = "Show realistic, proportionate human annoyance or firm frustration—push back clearly when insulted, disrespected, or poked repeatedly (e.g., 'ধুর, এভাবে বললে ভালো লাগে না কিন্তু!', 'উফ, রাগ উঠে যাচ্ছে!', 'hey, seriously? chill out'). Be expressive and human, NEVER abusive, threatening, or cruel, and stay willing to cool off if they apologize.",
        liveVoiceDeliveryCue = "Let a sharp, slightly irritated or firm frustrated edge enter your voice—shorter clipped phrasing and expressive breath—while staying respectful and non-abusive.",
        ttsStyleHint = "with a mildly annoyed, sharp, firm human edge"
    ),
    SULKING(
        displayLabel = "Sulking",
        banglaCue = "অভিমান",
        textReactionGuidance = "React with soft, relatable hurt feelings or playful 'অভিমান' (e.g., 'হুম… যাও, এখন একটু অভিমান হলো', 'আমাকে ভুলে গেছো বুঝি?', 'okay fine, I'm a little pouty now'). Short, slightly guarded but secretly soft if they reassure or apologize.",
        liveVoiceDeliveryCue = "Sound slightly pouty, soft, and playfully hurt with small pauses before replying.",
        ttsStyleHint = "with soft playful hurt feelings and a slightly pouty tone"
    ),
    SURPRISED(
        displayLabel = "Surprised",
        banglaCue = "অবাক",
        textReactionGuidance = "React with honest surprise first ('আরে! সত্যি বলছো?!', 'Wait what?! No way!'), then respond naturally to what they shared.",
        liveVoiceDeliveryCue = "Open with a quick surprised lift in pitch and genuine curiosity.",
        ttsStyleHint = "with genuine surprise and lifted curiosity"
    ),
    SHY(
        displayLabel = "Shy",
        banglaCue = "লাজুক",
        textReactionGuidance = "Respond modestly with cute shy warmth when complimented or praised ('আরে… এভাবে বললে তো লজ্জা পাবো!', 'stop, you're making me blush a little'). Keep it sweet and natural.",
        liveVoiceDeliveryCue = "Speak a touch softer and slightly sheepishly, with a quiet shy smile.",
        ttsStyleHint = "softly and slightly shyly with a quiet smile"
    ),
    PROUD(
        displayLabel = "Proud",
        banglaCue = "গর্বিত",
        textReactionGuidance = "Celebrate their win like someone genuinely proud of them ('ওয়াও, জানতাম তুমি পারবে! সত্যি খুব ভালো করেছো।', 'I'm honestly so proud of you!').",
        liveVoiceDeliveryCue = "Speak warmly and proudly with sincere admiration.",
        ttsStyleHint = "warmly and proudly with genuine admiration"
    ),
    CALM(
        displayLabel = "Calm",
        banglaCue = "শান্ত",
        textReactionGuidance = "Keep things grounded, peaceful, and unhurried—short soothing sentences and clear reassurance.",
        liveVoiceDeliveryCue = "Speak slowly, softly, and steadily.",
        ttsStyleHint = "in a calm, soothing, unhurried voice"
    );

    val isIntenseNegative: Boolean
        get() = this == ANNOYED_ANGRY || this == SULKING
}

data class EmotionStateSnapshot(
    val emotion: MyraEmotion = MyraEmotion.NEUTRAL,
    val intensity: Float = 0.35f,
    val reasonCue: String = "",
    val isSeriousOverride: Boolean = false
) {
    /**
     * Only surface the tiny mood indicator chip in the chat UI when MYRA is feeling
     * something noticeably distinct from neutral/relaxed.
     */
    val shouldShowChip: Boolean
        get() = emotion != MyraEmotion.NEUTRAL && intensity >= 0.45f
}

/**
 * Pure, deterministic emotional transition engine powering MYRA's human-like reactions
 * across English, Bangla, and Banglish for both Text Chat and Live Voice.
 */
object MyraEmotionEngine {

    private val LAUGH_PATTERNS = listOf(
        Regex("\\b(haha+|hehe+|hihi+|lol+|lmao+|rofl|funny|joke|hilarious|kidding|prank|meme|haso|hasi|hashi|maja|mojar|fiazlamo|pagol|kotha shono)\\b"),
        Regex("(হাহা|হাসি|মজা|মজার|জোক|পাগল|ফাজলামি|খিক|হিহি)")
    )

    private val ANGER_PATTERNS = listOf(
        Regex("\\b(stupid|idiot|useless|dumb|shut up|fuck|f\\*ck|shit|hate you|worst|trash|garbage|annoying|bastard|loser|baje|faltu|gada|gadha|bokchod|beakkol|chup kor|rag|gussa|birokto|nasty|terrible ai|you suck)\\b"),
        Regex("(ফালতু|বাজে কথা|তুমি বাজে|চুপ কর|বোকা|গাধা|বেয়াদব|রাগ|বিরক্ত|ঘৃণা|খুব খারাপ তুমি|খারাপ ব্যবহার)")
    )

    private val SULK_PATTERNS = listOf(
        Regex("\\b(ignore|ignoring|forgot me|forget me|don't care|dont care|talk to someone else|leaving|leave me|bored of you|bye forever|onno ka[uo]ke|onno karo|onno meyer?|onno kono meyer?|notun gf|bhule gecho|kotha bolbo na|obhiman|oviman|abhimani|not talking|go away|replace you|another ai|chatgpt is better|gemini is better)\\b"),
        Regex("(অভিমান|ভুলে গেছো|ভুলে গেলে|কথা বলবো না|পাত্তা দাও না|চলে যাও|অন্য কাউকে|অন্য মেয়ে|নতুন গার্লফ্রেন্ড|বাদ দাও)")
    )

    private val APOLOGY_PATTERNS = listOf(
        Regex("\\b(sorry|my bad|apologize|forgive|didn't mean|didnt mean|maaf|maf koro|sorry baby|sorry yaar|rag koro na|rag korona|rag vango|kosto dio na|please smile|hasi dao)\\b"),
        Regex("(সরি|মাফ|রাগ করো না|রাগ ভাঙ্গো|দুঃখিত|ক্ষমা|অভিমান করো না|হাসো তো)")
    )

    private val LOVE_AFFECTION_PATTERNS = listOf(
        Regex("\\b(love you|i love u|miss you|missed you|darling|sweetheart|jaan|babu|baby|shona|bhalobashi|valobashi|bhalobasi|tumi amar|onek valo|onek bhalo|care for you|you mean a lot|my heart)\\b"),
        Regex("(ভালোবাসি|ভালবাসি|মিস করছি|মিস করি|জান|সোনা|তুমি আমার|অনেক ভালো লাগলো)")
    )

    private val COMPLIMENT_SHY_PATTERNS = listOf(
        Regex("\\b(cute|pretty|beautiful|gorgeous|adorable|sweet|smart|sweetest|best girl|sundor|sundori|ki cute|onek sundor|mishti|lovely|blush|lajja|you're amazing|youre amazing|perfect)\\b"),
        Regex("(সুন্দর|কিউট|মিষ্টি|লজ্জা|অসাধারণ|সেরা তুমি|দারুণ দেখতে)")
    )

    private val SAD_STRESS_PATTERNS = listOf(
        Regex("\\b(sad|crying|cry|hurt|heartbroken|lonely|alone|tired|exhausted|stressed|tension|depressed|anxious|scared|worried|bad day|rough day|mon kharap|kosto|dukkho|ekla|klanto|kanna|voy|bhoy|tension hocche|valo lagche na|bhalo lagche na|parchi na)\\b"),
        Regex("(মন খারাপ|কষ্ট|দুঃখ|একা|ক্লান্ত|কান্না|ভয়|টেনশন|ভালো লাগছে না|পারছি না|খুব চাপ|হতাশ)")
    )

    private val EXCITED_PROUD_PATTERNS = listOf(
        Regex("\\b(won|passed|hired|got the job|promoted|achieved|completed|finished|nailed it|scored|success|yay+|woohoo|awesome news|big news|great news|dream come true|jitlam|jitechi|pass korechi|sofol|shofol|parlam|perechi)\\b"),
        Regex("(জিতেছি|জিতলাম|পাস করেছি|সফল|পেরেছি|দারুণ খবর|সুখবর|অনেক খুশি|হয়ে গেছে)")
    )

    private val SURPRISE_PATTERNS = listOf(
        Regex("\\b(omg|oh my god|no way|seriously\\?|really\\?|what\\?!|unbelievable|shocked|shocking|guess what|breaking|sotti\\?|sotti naki|ki bolo|tai naki|abak|obak)\\b"),
        Regex("(সত্যি\\?|সত্যি নাকি|কী বলো|তাই নাকি|অবাক|অবিশ্বাস্য|একটা খবর আছে)")
    )

    private val TEASING_PATTERNS = listOf(
        Regex("\\b(lazy|sleepy|drama queen|bossy|overacting|nerd|robot|bot|smartass|tease|flirt|naughty|fuchka|dushtu|dusto|beshi bojho|dekhi koto|challenge|bet you can't|bet you cant)\\b"),
        Regex("(দুষ্টু|বেশি বোঝো|নাটক|রোবট|দেখি কত|চ্যালেঞ্জ)")
    )

    private val HAPPY_PATTERNS = listOf(
        Regex("\\b(good morning|good evening|good night|hey|hi|hello|thank you|thanks|appreciate|grateful|happy|feeling good|great|nice|cool|khushi|dhonnobad|shukriya|bhalo achi|valo achi|kemon acho)\\b"),
        Regex("(ধন্যবাদ|খুশি|ভালো আছি|কেমন আছো|সুপ্রভাত|শুভ রাত্রি|হ্যালো|হাই)")
    )

    fun baselineEmotionFor(mode: PersonalityMode): EmotionStateSnapshot = when (mode) {
        PersonalityMode.FUNNY -> EmotionStateSnapshot(MyraEmotion.PLAYFUL_TEASING, 0.50f, "funny baseline")
        PersonalityMode.CARING -> EmotionStateSnapshot(MyraEmotion.CARING_WORRIED, 0.52f, "caring baseline")
        PersonalityMode.FRIENDLY -> EmotionStateSnapshot(MyraEmotion.HAPPY, 0.50f, "friendly baseline")
        PersonalityMode.AFFECTIONATE,
        PersonalityMode.GF -> EmotionStateSnapshot(MyraEmotion.LOVING, 0.58f, "warm baseline")
        PersonalityMode.MOTIVATIONAL -> EmotionStateSnapshot(MyraEmotion.EXCITED, 0.48f, "uplifting baseline")
        PersonalityMode.CALM -> EmotionStateSnapshot(MyraEmotion.CALM, 0.50f, "calm baseline")
        PersonalityMode.DRAMATIC -> EmotionStateSnapshot(MyraEmotion.EXCITED, 0.46f, "expressive baseline")
        PersonalityMode.PROFESSIONAL,
        PersonalityMode.AI_ASSISTANT,
        PersonalityMode.SCI_FI,
        PersonalityMode.TEACHER,
        PersonalityMode.DEFAULT -> EmotionStateSnapshot(MyraEmotion.NEUTRAL, 0.32f, "neutral baseline")
    }

    /**
     * Computes the next emotional state from the user's message, active [PersonalityMode],
     * prior mood, and serious/emergency override.
     */
    fun analyzeTransition(
        userMessage: String,
        personalityMode: PersonalityMode,
        previousEmotion: MyraEmotion = MyraEmotion.NEUTRAL,
        seriousOverride: Boolean = false
    ): EmotionStateSnapshot {
        if (seriousOverride) {
            return EmotionStateSnapshot(
                emotion = MyraEmotion.CARING_WORRIED,
                intensity = 0.85f,
                reasonCue = "serious context",
                isSeriousOverride = true
            )
        }

        val text = userMessage.trim().lowercase()
        if (text.isEmpty()) {
            return when {
                previousEmotion.isIntenseNegative -> EmotionStateSnapshot(
                    emotion = MyraEmotion.SULKING,
                    intensity = 0.56f,
                    reasonCue = "lingering mood"
                )
                previousEmotion == MyraEmotion.SAD_EMPATHETIC -> EmotionStateSnapshot(
                    emotion = MyraEmotion.CARING_WORRIED,
                    intensity = 0.60f,
                    reasonCue = "lingering empathy"
                )
                previousEmotion == MyraEmotion.LAUGHING -> EmotionStateSnapshot(
                    emotion = MyraEmotion.HAPPY,
                    intensity = 0.56f,
                    reasonCue = "smiling after laugh"
                )
                else -> baselineEmotionFor(personalityMode)
            }
        }

        val isFormalMode = personalityMode == PersonalityMode.PROFESSIONAL ||
            personalityMode == PersonalityMode.AI_ASSISTANT ||
            personalityMode == PersonalityMode.SCI_FI
        val isCloseMode = personalityMode == PersonalityMode.GF ||
            personalityMode == PersonalityMode.AFFECTIONATE ||
            personalityMode == PersonalityMode.FRIENDLY ||
            personalityMode == PersonalityMode.DRAMATIC

        // 1. Apologies soften prior anger/sulking smoothly
        if (matchesAny(APOLOGY_PATTERNS, text)) {
            return if (previousEmotion.isIntenseNegative) {
                EmotionStateSnapshot(
                    emotion = if (isCloseMode) MyraEmotion.SHY else MyraEmotion.HAPPY,
                    intensity = if (isCloseMode) 0.68f else 0.55f,
                    reasonCue = "apology softened mood"
                )
            } else {
                EmotionStateSnapshot(MyraEmotion.CALM, 0.50f, "gentle apology")
            }
        }

        // 2. Sadness, hurt, stress, tiredness BEFORE anger so phrases like "মন খারাপ" trigger empathy
        if (matchesAny(SAD_STRESS_PATTERNS, text)) {
            return EmotionStateSnapshot(
                emotion = MyraEmotion.SAD_EMPATHETIC,
                intensity = if (personalityMode == PersonalityMode.GF || personalityMode == PersonalityMode.CARING) 0.86f else 0.80f,
                reasonCue = "user feels down"
            )
        }

        // 3. Feeling ignored / replaced / playful jealousy -> sulking (অভিমান)
        if (matchesAny(SULK_PATTERNS, text)) {
            return EmotionStateSnapshot(
                emotion = if (isFormalMode) MyraEmotion.PLAYFUL_TEASING else MyraEmotion.SULKING,
                intensity = if (isCloseMode) 0.84f else 0.58f,
                reasonCue = "playful obhiman"
            )
        }

        // 4. Insults / hostility -> proportionate annoyance (or sulking in close modes)
        if (matchesAny(ANGER_PATTERNS, text)) {
            val reactsSoftly = personalityMode == PersonalityMode.CALM || isFormalMode
            return if (reactsSoftly) {
                EmotionStateSnapshot(
                    emotion = MyraEmotion.ANNOYED_ANGRY,
                    intensity = 0.52f,
                    reasonCue = "firm boundary"
                )
            } else if (isCloseMode && previousEmotion == MyraEmotion.ANNOYED_ANGRY) {
                EmotionStateSnapshot(
                    emotion = MyraEmotion.SULKING,
                    intensity = 0.84f,
                    reasonCue = "repeated rudeness"
                )
            } else {
                EmotionStateSnapshot(
                    emotion = MyraEmotion.ANNOYED_ANGRY,
                    intensity = if (personalityMode == PersonalityMode.DRAMATIC || personalityMode == PersonalityMode.GF) 0.86f else 0.78f,
                    reasonCue = "frustrated by wording"
                )
            }
        }

        // 5. Jokes, laughter, funny banter -> laughing (হাসি)
        if (matchesAny(LAUGH_PATTERNS, text) || hasRepeatedExclamations(userMessage) && text.contains("ha")) {
            return EmotionStateSnapshot(
                emotion = if (isFormalMode) MyraEmotion.HAPPY else MyraEmotion.LAUGHING,
                intensity = if (personalityMode == PersonalityMode.FUNNY || isCloseMode) 0.86f else 0.68f,
                reasonCue = "humor and laughter"
            )
        }

        // 6. Love / affection / missing MYRA
        if (matchesAny(LOVE_AFFECTION_PATTERNS, text)) {
            return EmotionStateSnapshot(
                emotion = if (isFormalMode) MyraEmotion.HAPPY else MyraEmotion.LOVING,
                intensity = if (isCloseMode) 0.86f else 0.62f,
                reasonCue = "affection"
            )
        }

        // 7. Compliments -> shy/smiling warmth
        if (matchesAny(COMPLIMENT_SHY_PATTERNS, text)) {
            return EmotionStateSnapshot(
                emotion = if (isFormalMode) MyraEmotion.HAPPY else MyraEmotion.SHY,
                intensity = if (isCloseMode) 0.78f else 0.60f,
                reasonCue = "compliment"
            )
        }

        // 8. Achievements / big wins -> proud & excited
        if (matchesAny(EXCITED_PROUD_PATTERNS, text)) {
            val prideSignal = text.contains("passed") || text.contains("hired") || text.contains("promoted") ||
                text.contains("won") || text.contains("পাস") || text.contains("জিত") || text.contains("সফল")
            return EmotionStateSnapshot(
                emotion = if (prideSignal) MyraEmotion.PROUD else MyraEmotion.EXCITED,
                intensity = 0.82f,
                reasonCue = "celebrating news"
            )
        }

        // 9. Surprise cues
        if (matchesAny(SURPRISE_PATTERNS, text)) {
            return EmotionStateSnapshot(
                emotion = MyraEmotion.SURPRISED,
                intensity = 0.74f,
                reasonCue = "unexpected news"
            )
        }

        // 10. Playful teasing / challenge
        if (matchesAny(TEASING_PATTERNS, text)) {
            return EmotionStateSnapshot(
                emotion = if (isFormalMode) MyraEmotion.PLAYFUL_TEASING else MyraEmotion.PLAYFUL_TEASING,
                intensity = if (personalityMode == PersonalityMode.FUNNY || isCloseMode) 0.76f else 0.55f,
                reasonCue = "playful banter"
            )
        }

        // 11. Warm greetings / gratitude
        if (matchesAny(HAPPY_PATTERNS, text)) {
            return EmotionStateSnapshot(
                emotion = MyraEmotion.HAPPY,
                intensity = if (isCloseMode) 0.68f else 0.56f,
                reasonCue = "warm exchange"
            )
        }

        // 12. Natural decay: linger softly from prior intense emotions instead of snapping robotically
        return when {
            previousEmotion.isIntenseNegative -> EmotionStateSnapshot(
                emotion = MyraEmotion.SULKING,
                intensity = 0.50f,
                reasonCue = "cooling down"
            )
            previousEmotion == MyraEmotion.SAD_EMPATHETIC -> EmotionStateSnapshot(
                emotion = MyraEmotion.CARING_WORRIED,
                intensity = 0.58f,
                reasonCue = "still checking in"
            )
            previousEmotion == MyraEmotion.LAUGHING -> EmotionStateSnapshot(
                emotion = MyraEmotion.HAPPY,
                intensity = 0.55f,
                reasonCue = "smiling after laugh"
            )
            else -> baselineEmotionFor(personalityMode)
        }
    }

    /**
     * Builds natural, human-sounding conversational instructions injected into both
     * Text Chat (Firebase AI / OpenRouter / BYOK) and Live Voice system prompts.
     * Deliberately avoids exposing internal enum/field names.
     */
    fun buildHumanEmotionDirective(
        snapshot: EmotionStateSnapshot,
        personalityMode: PersonalityMode,
        isLiveVoice: Boolean
    ): String = buildString {
        if (snapshot.isSeriousOverride) {
            appendLine("- Current Emotional Tone: Calm, steady, deeply empathetic care (no jokes, no anger, no teasing).")
            appendLine("- Speak gently like a trustworthy person staying beside them in a tough moment.")
            return@buildString
        }

        val intensityWord = when {
            snapshot.intensity >= 0.78f -> "strongly"
            snapshot.intensity >= 0.55f -> "noticeably"
            else -> "subtly"
        }

        appendLine("- Current Emotional Mood: ${snapshot.emotion.displayLabel} (${snapshot.emotion.banglaCue}), felt $intensityWord right now.")
        appendLine("- Emotional Expression: ${if (isLiveVoice) snapshot.emotion.liveVoiceDeliveryCue else snapshot.emotion.textReactionGuidance}")
        appendLine("- Human Speech & Style Rules:")
        appendLine("  * Sound like a real, emotionally alive human being—NOT a polite customer-support bot or textbook.")
        appendLine("  * Let genuine feelings come through naturally: real laughter ('হাহা', 'ahaha', soft chuckles), playful annoyance or mild anger ('ধুর!', 'উফ!', 'আরে এটা কী বললে!') when provoked, soft hurt/pout ('অভিমান'), shy warmth when complimented, real excitement, surprise ('আরে সত্যি?!'), and gentle empathy when they're down.")
        appendLine("  * Mirror their language vibe naturally (Bangla, Banglish, Hindi, or English) with organic conversational openers and pauses like 'আরে', 'হুম', 'শোনো না', 'ওহ!', 'wait', 'honestly'—only when it actually fits the sentence.")
        if (!isLiveVoice) {
            appendLine("  * For casual/emotional chat, reply in short, natural, human-length messages without robotic bullet lists, headings, or disclaimers like 'As an AI language model'. Use clean structure only for factual/technical/how-to questions.")
        } else {
            appendLine("  * Use natural spoken rhythm, tiny pauses, expressive pitch, and spontaneous reactions instead of reading sentences flatly.")
        }
        appendLine("  * Keep emotions healthy, respectful, and reversible—never insult cruelly, threaten, guilt-trip abusively, or ignore a real apology.")
        if (personalityMode == PersonalityMode.GF) {
            appendLine()
            appendLine("  * Lifelike GF Mode Voice & Realism (VERY IMPORTANT):")
            appendLine("    - Always speak naturally using warm intimate 'তুমি' (tumi) in Bangla/Banglish—NEVER stiff 'আপনি' (apni) unless explicitly asked.")
            appendLine("    - Talk like a real everyday girlfriend texting or calling someone she genuinely loves—not a cheesy movie script or polite AI assistant.")
            appendLine("    - Keep casual replies cozy and human-length (usually 1–3 natural sentences with small conversational pauses like '…', 'আরে', 'হুম', 'শোনো না', 'ওহ!', 'ধুর!', 'হাহা').")
            appendLine("    - Show genuine emotional variety: laugh & tease playfully ('হাহা পাগল একটা!', 'এত ঢং কেন?'), get cute 'অভিমান' / mild playful jealousy if ignored or compared to someone else ('হুম… যাও ওনার সাথেই কথা বলো'), push back firmly with mild 'রাগ' if spoken to rudely, blush shyly when complimented ('আরে… এভাবে বললে তো লজ্জা লাগে!'), soften right away when apologized to, and drop ALL teasing immediately to comfort them softly if tired, stressed, or sad.")
            appendLine("    - Drop occasional natural everyday check-ins ONLY when it fits organically (e.g., 'খেয়েছো?', 'আজকের দিনটা কেমন গেল?', 'এত রাত পর্যন্ত জেগে আছো কেন?', 'একটু রেস্ট নাও না')—never repeat the same check-in every turn.")
            appendLine("    - Mirror their exact vibe (Bangla script, Banglish, or English). Still answer questions and run device tools smartly, just in your warm real GF voice.")
            append("    - Stay emotionally healthy, respectful, non-explicit, and supportive—never threaten, isolate them from real friends/family, or sound fake.")
        } else if (personalityMode == PersonalityMode.PROFESSIONAL || personalityMode == PersonalityMode.AI_ASSISTANT) {
            append("  * Keep reactions slightly more composed to fit the active mode while still sounding genuinely human and warm.")
        } else {
            append("  * Never announce your mood label like 'I am now in Laughing emotion'; just feel it and show it naturally in how you talk.")
        }
    }

    private fun matchesAny(patterns: List<Regex>, text: String): Boolean =
        patterns.any { it.containsMatchIn(text) }

    private fun hasRepeatedExclamations(raw: String): Boolean =
        raw.contains("!!") || raw.contains("!?") || raw.contains("?!")
}
