package app.localchat.settings

import android.content.Context
import app.localchat.projects.Project
import java.util.zip.Inflater

/**
 * One project the app is built with: what it is, its license(s) and the copyright lines those ask to show.
 * [licenses] name texts in assets/licenses (without ".txt"); [notices] names a further notices file there, if the project has one.
 */
data class Notice(
    val name: String,
    val group: String,
    val license: String,
    val author: String,
    val version: String,
    val source: String,
    val copyright: String,
    val licenses: List<String>,
    val about: String = "",
    val notices: String = "",
)

/** Everything packed into the app that is not the app's own code. Keep it in step with THIRD_PARTY_NOTICES.md. */
object Notices {
    const val SOURCE = "github.com/abnormisdictum/LocalAI-Android"

    /** Opens the browser engine's own notices page (see [engine]) instead of a file. */
    const val ENGINE = "engine"

    private const val APP = "This app"
    private const val SCREENS = "Screens and text"
    private const val BROWSER = "In-chat browser"
    private const val TALK = "Talk assistant"
    private const val ART = "Artwork"

    val all = listOf(
        Notice(
            "LocalAI for Android", APP, "GPL-3.0", "This app's own code", "", SOURCE,
            "Copyright © 2026 the LocalAI-Android contributors.", listOf("GPL-3.0"),
            "Free software: you may share and change it under the GNU GPL version 3. It comes with no warranty. Not made by or affiliated with the LocalAI project.",
        ),
        Notice(
            "Jetpack Compose and AndroidX", SCREENS, "Apache-2.0", "Google, the Android Open Source Project", "Compose BOM 2026.12.00",
            "github.com/androidx/androidx", "Copyright The Android Open Source Project.", listOf("Apache-2.0"),
            "Includes activity, lifecycle, core, collection, emoji2, graphics and media3, with Guava, SnakeYAML and JSpecify (Apache-2.0) that they use.",
        ),
        Notice(
            "Material icons", SCREENS, "Apache-2.0", "Google", "1.7.8",
            "github.com/androidx/androidx", "Copyright The Android Open Source Project.", listOf("Apache-2.0"),
        ),
        Notice(
            "Kotlin", SCREENS, "Apache-2.0", "JetBrains", "2.4.21",
            "github.com/JetBrains/kotlin", "Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.", listOf("Apache-2.0"),
            "The standard library, kotlinx.coroutines and kotlinx.serialization.",
        ),
        Notice(
            "ZXing", SCREENS, "Apache-2.0", "The ZXing authors", "3.6.0",
            "github.com/zxing/zxing", "Copyright 2007-2026 ZXing authors.", listOf("Apache-2.0"),
            "Draws the QR code that pairs a device.",
        ),
        Notice(
            "CommonMark Java", SCREENS, "BSD-2-Clause", "Atlassian, Robin Stocker", "0.33.0",
            "github.com/commonmark/commonmark-java", "Copyright (c) 2015, Atlassian Pty Ltd.\nCopyright (c) 2015, Robin Stocker.\nAll rights reserved.", listOf("BSD-2-Clause"),
            "With its GitHub tables and strikethrough extensions.",
        ),
        Notice(
            "LaTeX for Compose", SCREENS, "MIT", "huarangmeng", "1.9.1",
            "github.com/huarangmeng/latex", "Copyright (c) 2026 huarangmeng.", listOf("MIT"),
            "Draws the formulas in replies.",
        ),
        Notice(
            "KaTeX fonts", SCREENS, "MIT", "Khan Academy and other contributors", "0.16.11",
            "github.com/KaTeX/KaTeX", "Copyright (c) 2013-2020 Khan Academy and other contributors.\nCopyright (c) 2018 Khan Academy.", listOf("MIT"),
            "The letters and signs of formulas.",
        ),
        Notice(
            "Compose Multiplatform", SCREENS, "Apache-2.0", "JetBrains", "1.12.2",
            "github.com/JetBrains/compose-multiplatform", "Copyright 2020-2026 JetBrains s.r.o. and respective authors and developers.", listOf("Apache-2.0"),
            "Loads the fonts of formulas.",
        ),
        Notice(
            "GeckoView (Firefox's engine)", BROWSER, "MPL-2.0 and others", "Mozilla, with its own notices page", "162.0 (20261214154921)",
            "github.com/mozilla-firefox/firefox", "Mozilla Foundation and contributors.", listOf("MPL-2.0"),
            "Firefox's engine, unchanged. It contains many other open-source parts (for example FFmpeg under the LGPL), each listed on the engine's own notices page.",
            ENGINE,
        ),
        Notice(
            "uBlock Origin", BROWSER, "GPL-3.0", "Raymond Hill and contributors", "1.77.4",
            "github.com/gorhill/uBlock", "Copyright (C) 2014-present Raymond Hill.", listOf("GPL-3.0"),
            "The signed extension, unchanged. The licenses of what it includes (CodeMirror, CSSTree, hsluv, js-beautify, the Inter and Metropolis fonts, Font Awesome) travel inside it.",
        ),
        Notice(
            "Decentraleyes", BROWSER, "MPL-2.0", "Thomas Rientjes; bundles jQuery and other libraries (MIT)", "3.0.3",
            "git.synz.io/Synzvato/decentraleyes", "Thomas Rientjes.", listOf("MPL-2.0", "MIT"),
            "The signed extension, unchanged. It carries copies of jQuery, jQuery UI, AngularJS, Backbone.js, Underscore.js, Ember.js, Dojo, Ext Core, Modernizr, Moment.js, MooTools, Prototype, script.aculo.us, SWFObject and the Web Font Loader, mostly under the MIT license.",
        ),
        Notice(
            "sherpa-onnx", TALK, "Apache-2.0", "Xiaomi Corp. and k2-fsa; includes OpenFst, Kaldi parts, kissfft, hclust-cpp, utf8proc, JSON for Modern C++", "2.0.4",
            "github.com/k2-fsa/sherpa-onnx",
            "Copyright (c) Xiaomi Corporation and the k2-fsa contributors.\n" +
                "OpenFst, kaldi-native-fbank, kaldi-native-io, kaldifst, kaldi-decoder, kaldi-hmm-gmm, simple-sentencepiece (Apache-2.0).\n" +
                "kissfft (BSD-3-Clause): Copyright (c) 2003-2010 Mark Borgerding. All rights reserved.\n" +
                "hclust-cpp (BSD-2-Clause): © 2011 Daniel Müllner, © 2018 Christoph Dalitz. All rights reserved.\n" +
                "utf8proc (MIT): Copyright (c) 2014-2021 Steven G. Johnson, Jiahao Chen, Tony Kelman, Jonas Fonseca and contributors; Copyright (c) 2009, 2013 Public Software Group e. V., Berlin.\n" +
                "JSON for Modern C++ (MIT): Copyright (c) 2013-2025 Niels Lohmann.",
            listOf("Apache-2.0", "BSD-3-Clause", "BSD-2-Clause", "MIT"),
        ),
        Notice(
            "ONNX Runtime", TALK, "MIT", "Microsoft, with its own notices", "1.28.2",
            "github.com/microsoft/onnxruntime", "Copyright (c) Microsoft Corporation.", listOf("MIT"),
            "Runs the speech models, inside sherpa-onnx.", "onnxruntime/ThirdPartyNotices",
        ),
        Notice(
            "Wake phrase model", TALK, "Apache-2.0", "k2-fsa Zipformer, trained on GigaSpeech", "3.3M, 2024-01-01",
            "github.com/k2-fsa/sherpa-onnx", "The k2-fsa / icefall authors.", listOf("Apache-2.0"),
        ),
        Notice(
            "Silero VAD", TALK, "MIT", "Silero Team", "",
            "github.com/snakers4/silero-vad", "Copyright (c) 2020-present Silero Team.", listOf("MIT"),
        ),
        Notice(
            "WeSpeaker ResNet34-LM", TALK, "CC-BY-4.0", "The WeSpeaker authors, trained on VoxCeleb", "voxceleb_resnet34_LM",
            "github.com/wenet-e2e/wespeaker", "The WeSpeaker authors. Trained on VoxCeleb by A. Nagrani, J. S. Chung and A. Zisserman.", listOf("CC-BY-4.0"),
            "Tells your voice from others for “Only my voice”. The copy from sherpa-onnx, which added a description of the model to the file.",
        ),
        Notice(
            "Moonshine tiny (English)", TALK, "MIT", "Moonshine AI", "2026-02-27",
            "github.com/moonshine-ai/moonshine", "Copyright (c) 2025 Useful Sensors, Inc. (dba Moonshine AI).", listOf("MIT"),
        ),
        Notice(
            "Kitten TTS nano 0.8", TALK, "Apache-2.0", "KittenML", "0.8 (int8)",
            "github.com/KittenML/KittenTTS", "KittenML.", listOf("Apache-2.0"),
        ),
        Notice(
            "English lexicon and number rules", TALK, "Apache-2.0", "k2-fsa, Misaki, NVIDIA NeMo", "",
            "github.com/k2-fsa/sherpa-onnx", "k2-fsa, with word lists from Misaki (Apache-2.0).\nNumber rules built from NVIDIA NeMo text processing, Copyright (c) NVIDIA CORPORATION.",
            listOf("Apache-2.0"),
        ),
        Notice(
            "LocalAI logo", ART, "MIT", "Ettore Di Giacinto, the LocalAI project", "commit b231ec0",
            "github.com/mudler/LocalAI", "Copyright (c) 2023-2025 Ettore Di Giacinto.", listOf("MIT"),
            "The app's icon, and the logo shown until your server's own loads. Used only to show which server the app works with.",
        ),
    )

    /** A license or notices text bundled in assets/licenses. */
    fun text(context: Context, name: String) = context.assets.open("licenses/$name.txt").bufferedReader().use { it.readText() }

    /**
     * The browser engine's own notices (its about:license page), cut into one HTML piece per license.
     * The page is inside the engine's omni.ja, a zip that Java's zip readers refuse because of Mozilla's
     * layout, so its local entry is found by name and inflated directly.
     */
    fun engine(context: Context): List<String> {
        val jar = context.assets.open("omni.ja").use { it.readBytes() }
        return pages(entry(jar, "chrome/toolkit/content/global/license.html").decodeToString())
    }

    /** The bytes of the zip entry [name] in [zip], read from its local header (stored or deflated). */
    fun entry(zip: ByteArray, name: String): ByteArray {
        val latin = String(zip, Charsets.ISO_8859_1)
        var at = latin.indexOf(name)
        while (at >= 30 && !latin.startsWith("PK\u0003\u0004", at - 30)) at = latin.indexOf(name, at + 1)
        check(at >= 30) { "$name not found" }
        val header = at - 30
        fun short(offset: Int) = (zip[header + offset].toInt() and 0xff) or ((zip[header + offset + 1].toInt() and 0xff) shl 8)
        fun int(offset: Int) = short(offset) or (short(offset + 2) shl 16)
        check(short(6) and 8 == 0) { "$name: sizes not in its local header" }
        val start = at + name.length + short(28)
        val data = zip.copyOfRange(start, start + int(18))
        if (short(8) == 0) return data
        return ByteArray(int(22)).also { out -> Inflater(true).run { setInput(data); inflate(out); end() } }
    }

    /** Splits the notices page at each license heading, with links taken out (the app never opens links) and preformatted line breaks kept. */
    fun pages(html: String) = html
        .substringAfter("<body")
        .replace(Regex("</?a\\b[^>]*>"), "")
        .replace(Regex("(?s)<pre>(.*?)</pre>")) { "<p>" + it.groupValues[1].replace("\n", "<br>") + "</p>" }
        .split("<h2")
        .mapIndexed { i, piece -> if (i == 0) piece.substringAfter(">") else "<h2$piece" }
}
