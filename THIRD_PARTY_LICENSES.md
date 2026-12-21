# Third-Party Licenses & Attributions

LuminaRead is licensed under the **Apache License 2.0** (see [LICENSE](LICENSE)). The following open-source fonts, dictionaries, and libraries are bundled or linked:

## Bundled Fonts (Committed in `app/src/main/assets/fonts/`, all SIL OFL 1.1)

| Font | File | Style | Upstream | License |
| :--- | :--- | :--- | :--- | :--- |
| **Noto Serif SC** (思源宋体) | `noto_serif_sc.otf` | Serif / Publishing | [notofonts/noto-cjk](https://github.com/notofonts/noto-cjk) | SIL OFL 1.1 |
| **Noto Sans SC** (思源黑体) | `noto_sans_sc.otf` | Sans-serif / Modern | [notofonts/noto-cjk](https://github.com/notofonts/noto-cjk) | SIL OFL 1.1 |
| **LXGW WenKai Lite** (霞鹜文楷) | `lxgw_wenkai.ttf` | Kaiti / Calligraphy | [lxgw/LxgwWenKai-Lite](https://github.com/lxgw/LxgwWenKai-Lite) | SIL OFL 1.1 |
| **ChillRoundM** (寒蝉全圆体) | `chill_round.ttf` | Rounded / Soft | [Warren2060/ChillRound](https://github.com/Warren2060/ChillRound) | SIL OFL 1.1 |
| **LXGW Marker Gothic** (霞鹜漫黑) | `lxgw_marker_gothic.ttf` | Marker / Handwritten | [lxgw/LxgwMarkerGothic](https://github.com/lxgw/LxgwMarkerGothic) | SIL OFL 1.1 |

## Offline Dictionaries (Excluded from Git, included in Release APKs)

| Dictionary | File | Upstream | License |
| :--- | :--- | :--- | :--- |
| **ECDICT** | `ecdict.db.gz` | [skywind3000/ECDICT](https://github.com/skywind3000/ECDICT) | MIT |
| **HanziDict** | `hanzi_dict.db.gz` | Compiled from [pwxcoo/chinese-xinhua](https://github.com/pwxcoo/chinese-xinhua) data | MIT |

## Core Libraries

- **AndroidX / Jetpack Compose / Material 3 / Room / DataStore / Adaptive** — Apache-2.0
- **Kyant0 Backdrop (`2.0.0`) & Capsule (`2.1.3`)** — Apache-2.0
- **Chris Banes Haze (`1.7.2`)** — Apache-2.0
- **OkHttp (`5.4.0`)** — Apache-2.0
- **Coil (`3.5.0`)** — Apache-2.0
- **Kotlinx Coroutines / Serialization** — Apache-2.0
- **Jsoup (`1.16.2`)** — MIT
- **JsoupXpath (`2.5.5`)** — Apache-2.0
- **Jayway JsonPath (`3.0.0`)** — Apache-2.0
- **Mozilla Rhino (`1.8.1`)** — MPL-2.0 (isolated in `com.luminaread.app.core.source.RhinoJsBridge`)
- **quick-chinese-transfer (`0.2.17`)** — Apache-2.0
