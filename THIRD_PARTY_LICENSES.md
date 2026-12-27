# Third-Party Licenses & Attributions

LuminaRead is licensed under the **Apache License 2.0** (see [LICENSE](LICENSE)). The following open-source fonts, dictionaries, and libraries are bundled or linked:

## Bundled Fonts (Committed in `app/src/main/assets/fonts/`, all SIL OFL 1.1)

| Font | File | Style | Upstream | License |
| :--- | :--- | :--- | :--- | :--- |
| **Noto Serif SC** (思源宋体 Regular & Bold) | `noto_serif_sc.otf`, `noto_serif_sc_bold.otf` | Serif / Publishing | [notofonts/noto-cjk](https://github.com/notofonts/noto-cjk) | SIL OFL 1.1 |
| **Noto Sans SC** (思源黑体) | `noto_sans_sc.otf` | Sans-serif / Modern | [notofonts/noto-cjk](https://github.com/notofonts/noto-cjk) | SIL OFL 1.1 |
| **LXGW WenKai Lite** (霞鹜文楷 Regular & Medium) | `lxgw_wenkai.ttf`, `lxgw_wenkai_bold.ttf` | Kaiti / Calligraphy | [lxgw/LxgwWenKai-Lite](https://github.com/lxgw/LxgwWenKai-Lite) | SIL OFL 1.1 |
| **Zhuque Fangsong** (朱雀仿宋 v0.212) | `zhuque_fangsong.ttf` | Fangsong / Literary | [TrionesType/zhuque](https://github.com/TrionesType/zhuque) | SIL OFL 1.1 |
| **LXGW Neo ZhiSong** (霞鹜新致宋 v1.071) | `lxgw_neozhisong.ttf` | Serif / Woodblock Book | [lxgw/LxgwNeoZhiSong](https://github.com/lxgw/LxgwNeoZhiSong) | SIL OFL 1.1 |
| **ChillRoundM** (寒蝉全圆体) | `chill_round.ttf` | Rounded / Soft | [Warren2060/ChillRound](https://github.com/Warren2060/ChillRound) | SIL OFL 1.1 |
| **LXGW Marker Gothic** (霞鹜漫黑) | `lxgw_marker_gothic.ttf` | Marker / Handwritten | [lxgw/LxgwMarkerGothic](https://github.com/lxgw/LxgwMarkerGothic) | SIL OFL 1.1 |

## Offline Dictionaries (Excluded from Git, included in Release APKs)

| Dictionary | File | Upstream | License |
| :--- | :--- | :--- | :--- |
| **ECDICT** | `ecdict.db.gz` | [skywind3000/ECDICT](https://github.com/skywind3000/ECDICT) | MIT |
| **HanziDict** | `hanzi_dict.db.gz` | Compiled from [pwxcoo/chinese-xinhua](https://github.com/pwxcoo/chinese-xinhua) data | MIT |

## Bundled Ambient Soundscapes (`app/src/main/assets/ambient/`)

Curated seamless field-recording loops sourced from [rafaelmardojai/blanket](https://github.com/rafaelmardojai/blanket) (`SOUNDS_LICENSING.md`), excluding any copyleft/share-alike tracks:

| Track | File | Author / Editor | Source | License |
| :--- | :--- | :--- | :--- | :--- |
| **Rain** (深夜细雨) | `rain.ogg` | alex36917 / Porrumentzio | [Freesound #524605](https://freesound.org/people/alex36917/sounds/524605/) | CC BY |
| **Fireplace** (壁炉柴火) | `fireplace.ogg` | ezwa | [SoundBible #1543](https://soundbible.com/1543-Fireplace.html) | Public Domain |
| **Wind** (林间清风) | `wind.ogg` | felix.blume / Porrumentzio | [Freesound #217506](https://freesound.org/people/felix.blume/sounds/217506/) | CC0 |
| **Waves** (静谧海浪) | `waves.ogg` | Luftrum / Porrumentzio | [Freesound #48412](https://freesound.org/people/Luftrum/sounds/48412/) | CC BY |

## Bundled OpenCC Phrase Dictionaries (`app/src/main/assets/opencc/`)

| Asset | Upstream | License |
| :--- | :--- | :--- |
| `st_phrases.tsv.gz`, `ts_phrases.tsv.gz` | Compiled from [BYVoid/OpenCC](https://github.com/BYVoid/OpenCC) (`STPhrases`, `STCharacters`, `TSPhrases`, `TSCharacters`, `TWVariants`, `HKVariants`) | Apache-2.0 |

## Bundled Offline Procedural Textures & Optical LUT (`app/src/main/assets/textures/`)

- `paper_*_{light,dark}.webp`, `wood_plank_{light,dark}.webp`, `optical_thin_film_lut.png` — deterministically baked offline via `tools/bake_flagship_assets.py` (Apache-2.0, LuminaRead).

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
