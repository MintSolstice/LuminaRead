package com.luminaread.app.core.source

/**
 * 发现榜单主流二级分类归并引擎（纯 JVM 可单测）：
 * - 一级大类：小说（榜单/男频/女频/轻小说/专题）、漫画（榜单/地区/题材/专题）
 * - 二级子频道：将各书源杂乱重复的原始标签（含异次元 `◯ ` / `⚪︎ ` 等装饰前缀）
 *   自动清洗并智能归并到主流细分品类。
 */
data class StandardExploreChannel(
    val id: String,
    val title: String,
    val categories: List<ExploreCategory>,
    val primaryGroupId: String = "",
    val primaryGroupTitle: String = ""
) {
    val sourceCount: Int get() = categories.map { it.sourceUrl }.distinct().size
}

data class StandardPrimaryGroup(
    val id: String,
    val title: String,
    val subChannels: List<StandardExploreChannel>
)

object ExploreCategoryNormalizer {

    private data class SubDef(
        val title: String,
        val keywords: List<String>
    )

    private data class PrimaryDef(
        val id: String,
        val title: String,
        val subs: List<SubDef>
    )

    private val DECOR_PREFIX_RE = Regex("^[\\s◯⚪︎○●◎★☆◆◇■□▲△►▸•·🔥📚🎨🗒⭐✨💯🌐🅰⛅🍙🌺💰💡❕🆔🇰🇷🇯🇵🇬🇧📶]+")
    private val DECOR_WRAPPERS_RE = Regex("[\\[\\]【】（）()《》<>]")

    private val NOVEL_PRIMARY_DEFS = listOf(
        PrimaryDef(
            id = "novel_rank",
            title = "榜单",
            subs = listOf(
                SubDef("热榜", listOf("总推", "月排行", "周排行", "日排行", "总榜", "热榜", "热门", "人气", "热销", "飙升", "畅销", "精选", "强推", "排行榜", "排行", "推荐", "月推", "周推", "日推")),
                SubDef("点击榜", listOf("点击")),
                SubDef("收藏榜", listOf("收藏")),
                SubDef("新书榜", listOf("新书", "新作", "最新", "更新")),
                SubDef("月票榜", listOf("月票", "打赏", "金榜")),
                SubDef("完本榜", listOf("完本榜", "完结榜", "全本榜"))
            )
        ),
        PrimaryDef(
            id = "novel_male",
            title = "男频",
            subs = listOf(
                SubDef("玄幻", listOf("玄幻", "高武", "斗气", "东方")),
                SubDef("奇幻", listOf("奇幻", "魔法", "异世", "异界", "西幻", "剑与魔法")),
                SubDef("仙侠", listOf("仙侠", "修真", "修仙", "洪荒", "封神", "古典", "道士")),
                SubDef("武侠", listOf("武侠", "江湖", "国术")),
                SubDef("都市", listOf("都市", "职场", "娱乐", "神豪", "现实", "商战", "兵王", "赘婿", "官场", "乡土", "奶爸")),
                SubDef("历史", listOf("历史", "架空", "穿越", "三国", "明朝", "大唐", "秦", "两宋", "清")),
                SubDef("军事", listOf("军事", "抗战", "铁血", "谍战", "战争")),
                SubDef("科幻", listOf("科幻", "星际", "未来", "进化", "赛博", "机甲")),
                SubDef("末世", listOf("末世", "废土", "丧尸", "灾变", "生存")),
                SubDef("游戏", listOf("游戏", "网游", "虚拟", "第四天灾")),
                SubDef("竞技", listOf("竞技", "体育", "电竞", "足球", "篮球")),
                SubDef("悬疑", listOf("悬疑", "推理", "侦探", "盗墓", "刑侦", "烧脑")),
                SubDef("灵异", listOf("灵异", "恐怖", "惊悚", "诡异", "克苏鲁", "鬼怪")),
                SubDef("诸天无限", listOf("诸天", "无限", "快穿", "时空"))
            )
        ),
        PrimaryDef(
            id = "novel_female",
            title = "女频",
            subs = listOf(
                SubDef("现言", listOf("现言", "现代言情", "豪门", "总裁", "婚恋", "言情", "女频", "女生")),
                SubDef("古言", listOf("古言", "古代言情", "宫廷", "王朝")),
                SubDef("幻言", listOf("幻言", "玄幻言情", "科幻空间", "重生")),
                SubDef("青春校园", listOf("校园", "青春", "暗恋", "学霸")),
                SubDef("仙侠言情", listOf("仙侠言情", "仙侠奇缘", "修仙女配")),
                SubDef("宫斗宅斗", listOf("宫斗", "宅斗", "权谋", "嫡女")),
                SubDef("种田经商", listOf("种田", "经商", "美食", "空间", "年代")),
                SubDef("甜宠", listOf("甜宠", "宠文", "先婚后爱", "团宠")),
                SubDef("女强", listOf("女强", "大女主", "爽文", "职场女")),
                SubDef("纯爱耽美", listOf("纯爱", "耽美", "bl", "双男主")),
                SubDef("百合", listOf("百合", "gl", "双女主"))
            )
        ),
        PrimaryDef(
            id = "novel_acg",
            title = "轻小说",
            subs = listOf(
                SubDef("轻小说", listOf("轻小说", "日轻", "变身")),
                SubDef("二次元", listOf("二次元", "动漫", "宅", "acg")),
                SubDef("同人", listOf("同人", "衍生")),
                SubDef("搞笑吐槽", listOf("搞笑", "吐槽", "沙雕", "轻松", "日常"))
            )
        ),
        PrimaryDef(
            id = "novel_topic",
            title = "专题",
            subs = listOf(
                SubDef("完本", listOf("完本", "全本", "完结", "已完")),
                SubDef("连载", listOf("连载", "更新")),
                SubDef("短篇", listOf("短篇", "故事", "随笔")),
                SubDef("精选免费", listOf("免费", "书库", "全部", "主页", "首页", "书单")),
                SubDef("其他", emptyList())
            )
        )
    )

    private val COMIC_PRIMARY_DEFS = listOf(
        PrimaryDef(
            id = "comic_rank",
            title = "榜单",
            subs = listOf(
                SubDef("热门", listOf("热门", "热榜", "人气", "飙升", "精选", "主页", "首页", "全部", "榜")),
                SubDef("排行", listOf("排行", "排名", "top", "总榜")),
                SubDef("更新", listOf("更新", "最近", "今日", "日更")),
                SubDef("新作", listOf("新作", "新书", "新漫", "上架", "最新")),
                SubDef("推荐", listOf("推荐", "强推", "主编", "安利")),
                SubDef("完结", listOf("完结", "完本", "全本", "已完"))
            )
        ),
        PrimaryDef(
            id = "comic_region",
            title = "地区",
            subs = listOf(
                SubDef("国漫", listOf("国漫", "国产", "内地", "大陆", "中国")),
                SubDef("日漫", listOf("日漫", "日本", "日更漫")),
                SubDef("韩漫", listOf("韩漫", "韩国")),
                SubDef("欧美", listOf("欧美", "美漫", "英语")),
                SubDef("港台", listOf("港台", "香港", "台湾"))
            )
        ),
        PrimaryDef(
            id = "comic_genre",
            title = "题材",
            subs = listOf(
                SubDef("热血", listOf("热血", "战斗", "格斗", "动作", "燃")),
                SubDef("冒险", listOf("冒险", "探险", "奇遇")),
                SubDef("奇幻", listOf("奇幻", "魔幻", "异界", "异世界", "穿越", "重生", "系统")),
                SubDef("科幻", listOf("科幻", "未来", "赛博", "末世", "星际")),
                SubDef("恋爱", listOf("恋爱", "纯爱", "甜宠", "言情", "霸总", "虐恋")),
                SubDef("校园", listOf("校园", "青春", "学园")),
                SubDef("搞笑", listOf("搞笑", "爆笑", "沙雕", "欢乐")),
                SubDef("日常", listOf("日常", "生活", "四格", "轻松", "萌系", "美食")),
                SubDef("治愈", listOf("治愈", "温馨", "暖心")),
                SubDef("古风", listOf("古风", "古装", "宫廷", "仙古", "历史", "武侠")),
                SubDef("玄幻", listOf("玄幻", "修真", "修仙", "仙侠", "神魔")),
                SubDef("悬疑", listOf("悬疑", "推理", "侦探", "烧脑", "犯罪")),
                SubDef("恐怖", listOf("恐怖", "惊悚", "灵异", "诡异", "鬼")),
                SubDef("机甲", listOf("机甲", "战争", "军事")),
                SubDef("后宫", listOf("后宫", "逆后宫", "多女主")),
                SubDef("体育", listOf("体育", "竞技", "运动", "足球", "篮球", "电竞")),
                SubDef("耽美", listOf("耽美", "bl", "腐", "双男主")),
                SubDef("百合", listOf("百合", "gl", "双女主"))
            )
        ),
        PrimaryDef(
            id = "comic_topic",
            title = "专题",
            subs = listOf(
                SubDef("少年", listOf("少年")),
                SubDef("少女", listOf("少女")),
                SubDef("青年", listOf("青年", "成人向", "大叔")),
                SubDef("全彩", listOf("全彩", "彩漫", "彩色")),
                SubDef("条漫", listOf("条漫", "长条", "竖屏")),
                SubDef("其他", emptyList())
            )
        )
    )

    val NOVEL_CHANNEL_ORDER: List<String> = NOVEL_PRIMARY_DEFS.flatMap { p -> p.subs.map { it.title } }
    val COMIC_CHANNEL_ORDER: List<String> = COMIC_PRIMARY_DEFS.flatMap { p -> p.subs.map { it.title } }

    fun cleanRawTitle(raw: String): String {
        var s = raw.trim()
        // 去掉首尾常见装饰符号，保留核心中文/英文标签
        s = s.replace(DECOR_PREFIX_RE, "")
        s = s.replace(DECOR_WRAPPERS_RE, " ")
        return s.trim().replace(Regex("\\s+"), " ").ifBlank { raw.trim() }
    }

    private fun resolveMapping(rawTitle: String, mediaType: Int): Triple<String, String, String> {
        val cleaned = cleanRawTitle(rawTitle).lowercase()
        val defs = if (mediaType == 2) COMIC_PRIMARY_DEFS else NOVEL_PRIMARY_DEFS

        // 小说模式下优先处理「完本/完结」与榜单类以免被「完本榜」误吃
        if (mediaType != 2) {
            if (cleaned.contains("总推") || cleaned.contains("月排行") || cleaned.contains("周排行") || cleaned.contains("日排行")) {
                val p = defs.first()
                return Triple(p.id, p.title, "热榜")
            }
            if (cleaned == "完本" || cleaned == "全本" || cleaned == "完结" || cleaned == "全本完结" || cleaned == "已完结") {
                val p = defs.first { it.id == "novel_topic" }
                return Triple(p.id, p.title, "完本")
            }
        }

        // 先尝试非「榜单」的精确题材词，避免「玄幻榜/都市推荐」全被吸进热榜，除非本身就是纯粹榜单名
        val rankPrimary = defs.first()
        val nonRankDefs = defs.drop(1)
        for (p in nonRankDefs) {
            for (sub in p.subs) {
                if (sub.keywords.isNotEmpty() && sub.keywords.any { cleaned.contains(it) }) {
                    // 特判：小说中"玄幻言情"优先进女频
                    if (mediaType != 2 && sub.title == "玄幻" && cleaned.contains("言情")) continue
                    return Triple(p.id, p.title, sub.title)
                }
            }
        }
        for (sub in rankPrimary.subs) {
            if (sub.keywords.isNotEmpty() && sub.keywords.any { cleaned.contains(it) }) {
                return Triple(rankPrimary.id, rankPrimary.title, sub.title)
            }
        }
        val fallbackPrimary = defs.last()
        return Triple(fallbackPrimary.id, fallbackPrimary.title, "其他")
    }

    fun mapRawCategoryToStandard(rawTitle: String, mediaType: Int): String =
        resolveMapping(rawTitle, mediaType).third

    /**
     * 生成「一级大类 -> 二级子频道」树状结构（仅包含实际有书源分类的节点）。
     */
    fun buildPrimaryGroups(
        rawCategories: List<ExploreCategory>,
        mediaType: Int
    ): List<StandardPrimaryGroup> {
        if (rawCategories.isEmpty()) return emptyList()
        val defs = if (mediaType == 2) COMIC_PRIMARY_DEFS else NOVEL_PRIMARY_DEFS
        val buckets = LinkedHashMap<Pair<String, String>, MutableList<ExploreCategory>>()
        for (cat in rawCategories) {
            val (pId, _, subTitle) = resolveMapping(cat.title, mediaType)
            buckets.getOrPut(pId to subTitle) { mutableListOf() }.add(cat)
        }
        val groups = mutableListOf<StandardPrimaryGroup>()
        for (p in defs) {
            val subs = mutableListOf<StandardExploreChannel>()
            for (subDef in p.subs) {
                val items = buckets[p.id to subDef.title]
                if (!items.isNullOrEmpty()) {
                    subs.add(
                        StandardExploreChannel(
                            id = "std_${mediaType}_${p.id}_${subDef.title}",
                            title = subDef.title,
                            categories = items.distinctBy { it.sourceUrl to it.urlTemplate },
                            primaryGroupId = p.id,
                            primaryGroupTitle = p.title
                        )
                    )
                }
            }
            if (subs.isNotEmpty()) {
                groups.add(
                    StandardPrimaryGroup(
                        id = p.id,
                        title = p.title,
                        subChannels = subs
                    )
                )
            }
        }
        return groups
    }

    fun groupExploreCategories(
        rawCategories: List<ExploreCategory>,
        mediaType: Int
    ): List<StandardExploreChannel> =
        buildPrimaryGroups(rawCategories, mediaType).flatMap { it.subChannels }
}
