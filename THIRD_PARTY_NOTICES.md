# Third-party notices

LocalAI for Android is free software under the [GNU General Public License version 3](LICENSE).
It is built with the open-source projects below, all packed into the app when it is built. The phone downloads none of them.

Full license texts are in [`app/src/main/assets/licenses/`](app/src/main/assets/licenses), which the app shows on its *Open-source licenses* page (Settings > About). Where a license asks for a copyright line, it is given here next to the project.

This app is not made by, affiliated with or endorsed by the LocalAI project. "LocalAI" and its logo belong to their owners and are used only to show which server the app works with.

---

## Screens and text

| Project | Version | License | Copyright |
|---|---|---|---|
| [Jetpack Compose](https://developer.android.com/jetpack/compose) and [AndroidX](https://github.com/androidx/androidx) (activity, lifecycle, core, collection, emoji2, graphics, media3 and the rest of their dependencies) | Compose BOM 2026.12.00 | Apache-2.0 | The Android Open Source Project |
| [Material icons for Compose](https://developer.android.com/reference/kotlin/androidx/compose/material/icons/Icons) (material-icons-extended) | 1.7.8 | Apache-2.0 | The Android Open Source Project, Google |
| [Kotlin standard library](https://github.com/JetBrains/kotlin), [kotlinx.coroutines](https://github.com/Kotlin/kotlinx.coroutines), [kotlinx.serialization](https://github.com/Kotlin/kotlinx.serialization) | 2.4.21 | Apache-2.0 | JetBrains s.r.o. and Kotlin Programming Language contributors |
| [Guava](https://github.com/google/guava) (failureaccess, listenablefuture; used by media3) | 33.3.1 | Apache-2.0 | The Guava Authors |
| [SnakeYAML](https://bitbucket.org/snakeyaml/snakeyaml) (used by GeckoView) | 2.2 | Apache-2.0 | SnakeYAML contributors |
| [JSpecify](https://github.com/jspecify/jspecify) annotations | 1.0.0 | Apache-2.0 | The JSpecify Authors |
| [ZXing](https://github.com/zxing/zxing) core (draws QR codes) | 3.6.0 | Apache-2.0 | ZXing authors |
| [commonmark-java](https://github.com/commonmark/commonmark-java), with its GFM tables and strikethrough extensions | 0.33.0 | BSD-2-Clause | Copyright (c) 2015, Atlassian Pty Ltd; Copyright (c) 2015, Robin Stocker |
| [LaTeX for Compose](https://github.com/huarangmeng/latex) (latex-renderer, draws formulas) | 1.9.1 | MIT | Copyright (c) 2026 huarangmeng |
| [KaTeX fonts](https://github.com/KaTeX/KaTeX) (in latex-fonts-katex) | 0.16.11 | MIT | Copyright (c) 2013-2020 Khan Academy and other contributors; Copyright (c) 2018 Khan Academy |
| [Compose Multiplatform](https://github.com/JetBrains/compose-multiplatform) (components-resources, loads those fonts) | 1.12.2 | Apache-2.0 | JetBrains s.r.o. and respective authors and developers |

None of these libraries ship a NOTICE file (checked in each published package).

## In-chat browser

| Project | Version | License | Copyright |
|---|---|---|---|
| [GeckoView](https://github.com/mozilla-firefox/firefox) (Firefox's engine) | 162.0.20261214154921 | MPL-2.0, plus the licenses of its own parts | Mozilla Foundation and contributors |
| [uBlock Origin](https://github.com/gorhill/uBlock) | 1.77.4 | GPL-3.0 | Copyright (C) 2014-present Raymond Hill |
| [Decentraleyes](https://git.synz.io/Synzvato/decentraleyes) | 3.0.3 | MPL-2.0 | Thomas Rientjes |

- **GeckoView** contains many other open-source parts (for example FFmpeg and other libraries under the LGPL-2.1, in `libmozavcodec.so`, `libmozavutil.so` and `liblgpllibs.so`). Their notices and license texts are Mozilla's own `about:license` page, which is inside the engine (`omni.ja`, `chrome/toolkit/content/global/license.html`). The engine is used unchanged, as Mozilla publishes it on maven.mozilla.org. Its source code is Mozilla's, at the Firefox source repository for this version.
- **uBlock Origin** and **Decentraleyes** are the signed extensions from their authors, unchanged. Each carries its own license file and the licenses of what it includes (for uBlock Origin: CodeMirror, CSSTree, hsluv and js-beautify under MIT, the Inter font under the SIL Open Font License 1.1, Font Awesome icons, the Metropolis font under the Unlicense, and the URLhaus filter list. For Decentraleyes: the copies of jQuery, jQuery UI, AngularJS, Backbone.js, Underscore.js, Ember.js, Dojo, Ext Core, Modernizr, Moment.js, MooTools, Prototype, script.aculo.us, SWFObject and the Web Font Loader that it serves in place of CDNs, each under its own license, mostly MIT). Their source code is at the links above, at the versions listed.

## Talk assistant

| Project | Version | License | Copyright |
|---|---|---|---|
| [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) (speech engine) | 2.0.4 | Apache-2.0 | Xiaomi Corporation and the k2-fsa contributors |
| [ONNX Runtime](https://github.com/microsoft/onnxruntime) (inside sherpa-onnx) | 1.28.2 | MIT | Copyright (c) Microsoft Corporation |
| Wake phrase: [Zipformer keyword spotter, GigaSpeech, 3.3M](https://github.com/k2-fsa/sherpa-onnx/releases/tag/kws-models) | 2024-01-01 | Apache-2.0 | The k2-fsa / icefall authors |
| Voice detection: [Silero VAD](https://github.com/snakers4/silero-vad) | from sherpa-onnx asr-models | MIT | Copyright (c) 2020-present Silero Team |
| Telling your voice from others ("Only my voice"): [WeSpeaker](https://github.com/wenet-e2e/wespeaker) ResNet34-LM, trained on [VoxCeleb](https://mm.kaist.ac.kr/datasets/voxceleb/) | `voxceleb_resnet34_LM`, from sherpa-onnx speaker-recongition-models | [CC-BY-4.0](https://creativecommons.org/licenses/by/4.0/) (WeSpeaker gives its models the license of their dataset) | The WeSpeaker authors; VoxCeleb by A. Nagrani, J. S. Chung and A. Zisserman |
| Speech to text: [Moonshine tiny, English](https://github.com/moonshine-ai/moonshine) | 2026-02-27 | MIT | Copyright (c) 2025 Useful Sensors, Inc. (dba Moonshine AI) |
| Voice: [Kitten TTS nano 0.8](https://github.com/KittenML/KittenTTS) (int8) | 0.8 | Apache-2.0 | KittenML |
| English pronunciation lexicon (`lexicon-en-us.txt`) | sherpa-onnx tts-models | Apache-2.0 | k2-fsa; word lists from [Misaki](https://github.com/hexgrad/misaki) (Apache-2.0) |
| English number reading rules (`english_tn.fst`) | sherpa-onnx tts-models | Apache-2.0 | Built from [NVIDIA NeMo text processing](https://github.com/NVIDIA/NeMo-text-processing), Copyright (c) NVIDIA CORPORATION |

sherpa-onnx's native library is built with these, under these licenses:

| Part | License | Copyright |
|---|---|---|
| [OpenFst](https://github.com/csukuangfj/openfst) | Apache-2.0 | Google and the OpenFst authors |
| [kaldi-native-fbank](https://github.com/csukuangfj/kaldi-native-fbank), [kaldi-native-io](https://github.com/csukuangfj/kaldi-native-io), [kaldifst](https://github.com/k2-fsa/kaldifst), [kaldi-decoder](https://github.com/k2-fsa/kaldi-decoder), [kaldi-hmm-gmm](https://github.com/csukuangfj/kaldi-hmm-gmm) | Apache-2.0 | Xiaomi Corporation, Johns Hopkins University and the Kaldi authors |
| [simple-sentencepiece](https://github.com/pkufool/simple-sentencepiece) | Apache-2.0 | Wei Kang and contributors |
| [kissfft](https://github.com/mborgerding/kissfft) | BSD-3-Clause | Copyright (c) 2003-2010 Mark Borgerding |
| [hclust-cpp](https://github.com/csukuangfj/hclust-cpp) | BSD-2-Clause | © 2011 Daniel Müllner; © 2018 Christoph Dalitz |
| [utf8proc](https://github.com/JuliaStrings/utf8proc) | MIT and the Unicode data license | Copyright (c) 2014-2021 Steven G. Johnson, Jiahao Chen, Tony Kelman, Jonas Fonseca and contributors; Copyright (c) 2009, 2013 Public Software Group e. V., Berlin |
| [JSON for Modern C++](https://github.com/nlohmann/json) | MIT | Copyright (c) 2013-2025 Niels Lohmann |

ONNX Runtime's own third-party notices are its [ThirdPartyNotices.txt](https://github.com/microsoft/onnxruntime/blob/v1.28.2/ThirdPartyNotices.txt) for this version, packed into the app at build time (pinned by SHA-256).

## Artwork

| Item | License | Copyright |
|---|---|---|
| [LocalAI](https://github.com/mudler/LocalAI) logo (`core/http/static/logo.png` at commit `b231ec0`), the app's icon and fallback logo | MIT (the LocalAI repository's license) | Copyright (c) 2023-2025 Ettore Di Giacinto |

---

## How the license terms are met

- **Copies of the licenses.** Apache-2.0, MIT, BSD, MPL-2.0 and CC-BY-4.0 ask that their text (or, for CC-BY-4.0, a way to it) and copyright lines travel with the app. They are packed into the app and shown on its *Open-source licenses* page (Settings > About), with ONNX Runtime's notices (fetched and pinned at build time) and the browser engine's own notices page (read from the engine inside the app).
- **GPL-3.0 "Appropriate Legal Notices".** Settings > About shows the copyright, that the app is under the GPL with no warranty, and the way to the license and the source. It is reachable before connecting too.
- **GPL-3.0 (this app and uBlock Origin).** The app's complete source is this repository, and each release is built from a tagged commit. uBlock Origin is shipped unchanged; its source is at its repository, tag 1.77.4.
- **MPL-2.0 (GeckoView, Decentraleyes).** Shipped unchanged, so the source to point to is the upstream source for each listed version.
- **LGPL-2.1 (parts of GeckoView).** They stay separate shared libraries inside the engine, unchanged; source is Mozilla's.
- **Apache-2.0 section 4(b).** Nothing from these projects is modified; the app only uses them.
- **CC-BY-4.0 (WeSpeaker model).** It names the authors, the license and the change: sherpa-onnx added a description of the model (metadata) to the file. The app ships that copy unchanged.

## License compatibility with GPL-3.0

Everything above can be combined with a GPL-3.0 app:

- Apache-2.0, MIT, BSD-2-Clause, BSD-3-Clause, the Unicode data license and the Unlicense are permissive and compatible with GPL-3.0.
- MPL-2.0 allows combination with GPL code (MPL-2.0 section 3.3), unless a file is marked "Incompatible With Secondary Licenses". None of the shipped MPL code is.
- CC-BY-4.0 is compatible with GPL-3.0. The model is a data file beside the app's code.
- LGPL-2.1 and GPL-3.0 (uBlock Origin) are compatible with GPL-3.0.
- The SIL Open Font License fonts inside uBlock Origin are separate files used only by that extension.

Notes that are not license conflicts, but worth knowing:

- **GigaSpeech.** The wake phrase model is released under Apache-2.0, but it was trained on the GigaSpeech audio, which is offered only for non-commercial research and education. The dataset's terms say a model's license is separate from the dataset's. For a free, non-commercial app this is fine; anyone selling a product built on it should check it themselves.
- **Moonshine.** Only Moonshine's English models are MIT. Its models for other languages are under a non-commercial community license, so a future non-English speech model must not be one of those.
- **LocalAI name and logo.** The MIT license covers copying the logo, not trademarks. The app uses LocalAI's name and logo to show which server it works with, and says it is not affiliated with the LocalAI project.
