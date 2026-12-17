package cp.player.app.ai

import cp.player.app.i18n.AiStringsZh
import cp.player.app.ui.component.formatAiHitSemanticBadge
import cp.player.app.ui.component.formatAiHitSupportingText
import cp.player.app.ui.component.formatAiIntentSummary
import cp.player.core.ai.AiConfig
import cp.player.core.ai.AiProviderType
import cp.player.core.music.StyleTag
import cp.player.core.music.TrackSummary
import kotlinx.coroutines.test.runTest
import java.io.File
import java.nio.file.Files
import kotlin.math.ln
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * AI 曲库搜索评测集与端到端回归测试（30 条固定基准查询）。
 *
 * 用于在调整权重、阈值、分词策略、歌曲画像或切换向量模型前后跑一遍量化指标：
 * - Recall@5 / MRR / NDCG@5
 * - 排除项零违例（Exclusion Violation Rate = 0）
 * - 中文分词、年代/语种约束、匹配理由展示
 */
class AiSearchEvaluationTest {

    private val tempDirs = mutableListOf<File>()

    private fun newTempDir(): File = Files.createTempDirectory("cp-eval-test-").toFile().also {
        tempDirs += it
    }

    @AfterTest
    fun cleanup() {
        tempDirs.forEach { it.deleteRecursively() }
        tempDirs.clear()
    }

    private data class TrackSpec(
        val id: String,
        val name: String,
        val artist: String,
        val album: String? = null,
        val source: AiSearchSource = AiSearchSource.LOCAL,
        val detail: String? = null,
        val tags: Set<String> = emptySet(),
        val year: Int? = null,
        val lyrics: String? = null,
        val profile: SongProfile? = null,
    ) {
        fun toTrack(): TrackSummary = TrackSummary(
            id = id,
            name = name,
            artist = artist,
            album = album,
            coverUrl = null,
            durationMs = 220_000L,
            originalMediaId = id,
        )
    }

    private data class EvalCase(
        val id: Int,
        val category: String,
        val query: String,
        val expectedTop5Ids: Set<String>,
        val forbiddenIds: Set<String> = emptySet(),
        val followUpQuery: String? = null,
        val expectedAfterFollowUpIds: Set<String> = emptySet(),
        val forbiddenAfterFollowUpIds: Set<String> = emptySet(),
    )

    private fun sampleCatalog(): List<StyleTag> = listOf(
        StyleTag("s_pop", "流行", "Pop"),
        StyleTag("s_ballad", "抒情", "Ballad"),
        StyleTag("s_folk", "民谣", "Folk"),
        StyleTag("s_elec", "电子", "Electronic"),
        StyleTag("s_rap", "说唱", "Rap"),
        StyleTag("s_rock", "摇滚", "Rock"),
        StyleTag("s_jazz", "爵士", "Jazz"),
        StyleTag("s_light", "轻音乐", "Easy Listening"),
        StyleTag("s_acg", "二次元", "ACG"),
        StyleTag("s_rnb", "R&B", "R&B"),
        StyleTag("s_ancient", "古风", "Chinese Style"),
        StyleTag("s_classical", "古典", "Classical"),
    )

    private fun sampleLibrary(): List<TrackSpec> = listOf(
        TrackSpec(
            id = "t_jay_qingtian",
            name = "晴天",
            artist = "周杰伦",
            album = "叶惠美",
            tags = setOf("流行", "华语"),
            year = 2003,
            lyrics = "[00:10.00]故事的小黄花 从出生那年就飘着",
            profile = SongProfile("t_jay_qingtian", listOf("流行", "抒情"), listOf("怀旧", "温柔"), listOf("雨天", "校园"), "华语", "00年代", "青春校园抒情", "h"),
        ),
        TrackSpec(
            id = "t_jay_yequ",
            name = "夜曲",
            artist = "周杰伦",
            album = "十一月的萧邦",
            tags = setOf("流行", "抒情"),
            year = 2005,
            lyrics = "为你弹奏萧邦的夜曲 纪念我死去的爱情",
            profile = SongProfile("t_jay_yequ", listOf("抒情", "R&B"), listOf("伤感", "深夜"), listOf("夜晚", "独处"), "华语", "00年代", "古典钢琴融合伤感R&B", "h"),
        ),
        TrackSpec(
            id = "t_jay_nunchucks",
            name = "双截棍",
            artist = "周杰伦",
            album = "范特西",
            tags = setOf("说唱", "摇滚"),
            year = 2001,
            profile = SongProfile("t_jay_nunchucks", listOf("说唱", "摇滚"), listOf("热血", "燃"), listOf("运动", "健身"), "华语", "00年代", "快节奏中国风说唱", "h"),
        ),
        TrackSpec(
            id = "t_taylor_lover",
            name = "Lover",
            artist = "Taylor Swift",
            album = "Lover",
            tags = setOf("流行", "Pop"),
            year = 2019,
            profile = SongProfile("t_taylor_lover", listOf("流行", "抒情"), listOf("浪漫", "温柔"), listOf("婚礼", "夜晚"), "英语", "10年代", "复古浪漫英文情歌", "h"),
        ),
        TrackSpec(
            id = "t_taylor_shake",
            name = "Shake It Off",
            artist = "Taylor Swift",
            album = "1989",
            tags = setOf("流行", "舞曲"),
            year = 2014,
            profile = SongProfile("t_taylor_shake", listOf("流行", "舞曲"), listOf("欢快", "活力"), listOf("跑步", "健身"), "英语", "10年代", "轻快洗脑流行舞曲", "h"),
        ),
        TrackSpec(
            id = "t_eason_k歌",
            name = "K歌之王",
            artist = "陈奕迅",
            album = "打得火热",
            tags = setOf("粤语", "抒情"),
            year = 2000,
            profile = SongProfile("t_eason_k歌", listOf("抒情", "流行"), listOf("伤感", "失恋"), listOf("KTV", "深夜"), "粤语", "00年代", "港乐经典伤感抒情", "h"),
        ),
        TrackSpec(
            id = "t_beyond_haikuo",
            name = "海阔天空",
            artist = "Beyond",
            album = "乐与怒",
            tags = setOf("摇滚", "粤语"),
            year = 1993,
            profile = SongProfile("t_beyond_haikuo", listOf("摇滚", "经典"), listOf("热血", "励志"), listOf("开车", "怀旧"), "粤语", "90年代", "90年代香港摇滚经典", "h"),
        ),
        TrackSpec(
            id = "t_jacky_wenbie",
            name = "吻别",
            artist = "张学友",
            album = "吻别",
            tags = setOf("流行", "抒情"),
            year = 1993,
            profile = SongProfile("t_jacky_wenbie", listOf("抒情", "经典"), listOf("伤感", "怀旧"), listOf("深夜"), "华语", "90年代", "90年代经典情歌", "h"),
        ),
        TrackSpec(
            id = "t_faye_hongdou",
            name = "红豆",
            artist = "王菲",
            album = "唱游",
            tags = setOf("流行", "抒情"),
            year = 1998,
            profile = SongProfile("t_faye_hongdou", listOf("抒情", "流行"), listOf("温柔", "伤感"), listOf("雨天", "深夜"), "华语", "90年代", "细腻温柔的90年代华语金曲", "h"),
        ),
        TrackSpec(
            id = "t_einaudi_nuvole",
            name = "Nuvole Bianche",
            artist = "Ludovico Einaudi",
            album = "Una Mattina",
            tags = setOf("轻音乐", "纯音乐", "古典"),
            year = 2004,
            profile = SongProfile("t_einaudi_nuvole", listOf("轻音乐", "古典"), listOf("安静", "治愈", "舒缓"), listOf("下雨天", "写代码", "学习", "专注", "失眠"), "纯音乐", "00年代", "极简温柔钢琴独奏", "h"),
        ),
        TrackSpec(
            id = "t_sakamoto_merry",
            name = "Merry Christmas Mr. Lawrence",
            artist = "坂本龙一",
            album = "Merry Christmas Mr. Lawrence",
            tags = setOf("轻音乐", "纯音乐", "古典"),
            year = 1983,
            profile = SongProfile("t_sakamoto_merry", listOf("轻音乐", "古典"), listOf("安静", "治愈", "忧伤"), listOf("雨天", "写代码", "学习", "深夜", "专注"), "纯音乐", "80年代", "隽永空灵钢琴器乐", "h"),
        ),
        TrackSpec(
            id = "t_lofi_rain",
            name = "Rainy Study Beats",
            artist = "Chillhop Beats",
            album = "Late Night Coffee",
            tags = setOf("Lo-Fi", "轻音乐"),
            year = 2022,
            profile = SongProfile("t_lofi_rain", listOf("Lo-Fi", "轻音乐"), listOf("放松", "专注", "安静"), listOf("写代码", "学习", "雨天", "咖啡馆", "深夜"), "纯音乐", "20年代", "雨声伴奏的低保真学习节奏", "h"),
        ),
        TrackSpec(
            id = "t_mao_chengdu",
            name = "像我这样的人",
            artist = "毛不易",
            album = "平凡的一天",
            tags = setOf("民谣"),
            year = 2018,
            lyrics = "像我这样迷茫的人 像我这样寻找的人",
            profile = SongProfile("t_mao_chengdu", listOf("民谣", "抒情"), listOf("伤感", "治愈", "安静"), listOf("一个人", "深夜", "发呆"), "华语", "10年代", "叙事感温柔孤独民谣", "h"),
        ),
        TrackSpec(
            id = "t_zhao_chengdu",
            name = "成都",
            artist = "赵雷",
            album = "无法长大",
            tags = setOf("民谣"),
            year = 2016,
            profile = SongProfile("t_zhao_chengdu", listOf("民谣"), listOf("温柔", "怀旧", "安静"), listOf("散步", "一个人", "发呆", "雨天"), "华语", "10年代", "温暖城市民谣", "h"),
        ),
        TrackSpec(
            id = "t_haomeimei_happy",
            name = "风从海面吹过来",
            artist = "好妹妹",
            album = "春生",
            tags = setOf("民谣"),
            year = 2012,
            lyrics = "风从海面吹过来 夏天的阳光很轻快",
            profile = SongProfile("t_haomeimei_happy", listOf("民谣"), listOf("欢快", "轻松", "治愈"), listOf("清晨", "通勤", "海边", "夏天"), "华语", "10年代", "轻快明亮的清新民谣", "h"),
        ),
        TrackSpec(
            id = "t_garrix_animals",
            name = "Animals",
            artist = "Martin Garrix",
            album = "Animals",
            tags = setOf("电子", "EDM", "舞曲"),
            year = 2013,
            profile = SongProfile("t_garrix_animals", listOf("电子", "舞曲"), listOf("燃", "热血", "动感"), listOf("车载", "跑步", "健身", "重低音"), "纯音乐", "10年代", "高能重低音电音舞曲", "h"),
        ),
        TrackSpec(
            id = "t_walker_faded",
            name = "Faded",
            artist = "Alan Walker",
            album = "Different World",
            tags = setOf("电子", "EDM"),
            year = 2015,
            profile = SongProfile("t_walker_faded", listOf("电子", "流行"), listOf("空灵", "忧伤", "燃"), listOf("车载", "夜晚", "跑步"), "英语", "10年代", "空灵电音代表作", "h"),
        ),
        TrackSpec(
            id = "t_yoasobi_idol",
            name = "アイドル",
            artist = "YOASOBI",
            album = "THE BOOK 3",
            tags = setOf("二次元", "ACG", "流行"),
            year = 2023,
            lyrics = "無敵の笑顔で荒らすメディア",
            profile = SongProfile("t_yoasobi_idol", listOf("二次元", "流行", "电子"), listOf("燃", "热血", "动感"), listOf("跑步", "运动"), "日语", "20年代", "高速高能日系动画主题曲", "h"),
        ),
        TrackSpec(
            id = "t_radwimps_zenzen",
            name = "なんでもないや",
            artist = "RADWIMPS",
            album = "君の名は。",
            tags = setOf("二次元", "摇滚"),
            year = 2016,
            lyrics = "二人の間 通り過ぎた風は どこから寂しさを運んで来たの",
            profile = SongProfile("t_radwimps_zenzen", listOf("二次元", "抒情"), listOf("温柔", "感动", "治愈"), listOf("深夜", "散步"), "日语", "10年代", "温柔日系动画抒情曲", "h"),
        ),
        TrackSpec(
            id = "t_newjeans_hype",
            name = "Hype Boy",
            artist = "NewJeans",
            album = "New Jeans",
            tags = setOf("K-Pop", "R&B"),
            year = 2022,
            lyrics = "너 없인 매일 매일이 yeah 재미없어 어쩌지",
            profile = SongProfile("t_newjeans_hype", listOf("K-Pop", "舞曲", "R&B"), listOf("轻快", "动感", "欢快"), listOf("通勤", "跳舞"), "韩语", "20年代", "清爽韩语女团舞曲", "h"),
        ),
        TrackSpec(
            id = "t_takeuchi_plastic",
            name = "Plastic Love",
            artist = "竹内まりや",
            album = "Variety",
            tags = setOf("City Pop", "复古"),
            year = 1984,
            profile = SongProfile("t_takeuchi_plastic", listOf("City Pop", "复古", "迪斯科"), listOf("浪漫", "复古", "微醺"), listOf("夜晚", "开车"), "日语", "80年代", "经典80年代日语City Pop", "h"),
        ),
        TrackSpec(
            id = "t_abbas_disco",
            name = "Dancing Queen",
            artist = "ABBA",
            album = "Arrival",
            tags = setOf("迪斯科", "Disco", "流行"),
            year = 1976,
            profile = SongProfile("t_abbas_disco", listOf("迪斯科", "复古", "舞曲"), listOf("欢快", "复古"), listOf("派对", "跳舞"), "英语", "70年代", "70/80年代经典复古迪斯科", "h"),
        ),
        TrackSpec(
            id = "t_weeknd_blinding",
            name = "Blinding Lights",
            artist = "The Weeknd",
            album = "After Hours",
            tags = setOf("R&B", "电子"),
            year = 2020,
            profile = SongProfile("t_weeknd_blinding", listOf("R&B", "电子", "复古"), listOf("燃", "动感", "霓虹"), listOf("开车", "跑步", "健身"), "英语", "20年代", "合成器流行欧美R&B", "h"),
        ),
        TrackSpec(
            id = "t_frank_pink",
            name = "Pink + White",
            artist = "Frank Ocean",
            album = "Blonde",
            tags = setOf("R&B", "灵魂"),
            year = 2016,
            profile = SongProfile("t_frank_pink", listOf("R&B"), listOf("温柔", "松弛", "浪漫"), listOf("下午茶", "散步"), "英语", "10年代", "细腻丝滑欧美R&B", "h"),
        ),
        TrackSpec(
            id = "t_norah_come",
            name = "Come Away With Me",
            artist = "Norah Jones",
            album = "Come Away With Me",
            tags = setOf("爵士", "民谣"),
            year = 2002,
            profile = SongProfile("t_norah_come", listOf("爵士", "民谣"), listOf("慵懒", "温柔", "放松"), listOf("咖啡馆", "下午茶", "深夜"), "英语", "00年代", "慵懒咖啡馆爵士小调", "h"),
        ),
        TrackSpec(
            id = "t_evans_waltz",
            name = "Waltz for Debby",
            artist = "Bill Evans",
            album = "Waltz for Debby",
            tags = setOf("爵士", "纯音乐"),
            year = 1961,
            profile = SongProfile("t_evans_waltz", listOf("爵士", "轻音乐"), listOf("安静", "慵懒", "放松"), listOf("咖啡馆", "下午茶", "学习"), "纯音乐", "60年代", "经典钢琴爵士三重奏", "h"),
        ),
        TrackSpec(
            id = "t_escape_star",
            name = "夜空中最亮的星",
            artist = "逃跑计划",
            album = "世界",
            tags = setOf("摇滚", "流行"),
            year = 2011,
            lyrics = "夜空中最亮的星 能否听清 我祈祷拥有一颗透明的心灵",
            profile = SongProfile("t_escape_star", listOf("摇滚", "流行"), listOf("治愈", "感动", "热血"), listOf("夜晚", "星空", "宇宙"), "华语", "10年代", "仰望星空的温柔摇滚", "h"),
        ),
        TrackSpec(
            id = "t_coldplay_sky",
            name = "A Sky Full of Stars",
            artist = "Coldplay",
            album = "Ghost Stories",
            tags = setOf("流行", "电子", "摇滚"),
            year = 2014,
            lyrics = "Cause you're a sky full of stars I'm gonna give you my heart",
            profile = SongProfile("t_coldplay_sky", listOf("流行", "电子"), listOf("浪漫", "燃"), listOf("星空", "宇宙", "夜晚"), "英语", "10年代", "璀璨星空电子摇滚", "h"),
        ),
        TrackSpec(
            id = "t_yinlin_gufeng",
            name = "牵丝戏",
            artist = "银临",
            album = "腐草为萤",
            tags = setOf("古风", "中国风"),
            year = 2015,
            lyrics = "嘲笑谁恃美扬威 没了心如何相配",
            profile = SongProfile("t_yinlin_gufeng", listOf("古风"), listOf("凄美", "戏腔"), listOf("独处", "阅读"), "华语", "10年代", "婉转戏腔古风佳作", "h"),
        ),
        TrackSpec(
            id = "t_kendrick_humble",
            name = "HUMBLE.",
            artist = "Kendrick Lamar",
            album = "DAMN.",
            tags = setOf("说唱", "Hip-Hop"),
            year = 2017,
            profile = SongProfile("t_kendrick_humble", listOf("说唱"), listOf("强硬", "炸裂"), listOf("健身", "跑步"), "英语", "10年代", "硬核欧美说唱", "h"),
        ),
        TrackSpec(
            id = "t_crowd_morning",
            name = "早安，晨之美",
            artist = "卢广仲",
            album = "100种生活",
            tags = setOf("流行", "民谣"),
            year = 2008,
            lyrics = "对啊对啊 对啊对啊 吃早餐才是一件很嘻哈的事情",
            profile = SongProfile("t_crowd_morning", listOf("流行", "民谣"), listOf("欢快", "轻松", "治愈"), listOf("清晨", "通勤"), "华语", "00年代", "元气清晨通勤轻快民谣", "h"),
        ),
        TrackSpec(
            id = "t_jj_jiangnan",
            name = "江南",
            artist = "林俊杰",
            album = "第二天堂",
            tags = setOf("流行", "R&B", "古风"),
            year = 2004,
            lyrics = "风到这里就是粘 粘住过客的思念",
            profile = SongProfile("t_jj_jiangnan", listOf("流行", "R&B", "古风"), listOf("温柔", "怀旧"), listOf("雨天"), "华语", "00年代", "00年代华语R&B中国风代表作", "h"),
        ),
    )

    private val semanticConcepts = listOf(
        listOf("周杰伦", "晴天", "夜曲", "双截棍"),
        listOf("taylor", "swift", "lover", "shake"),
        listOf("抒情", "慢歌", "温柔", "情歌", "ballad"),
        listOf("民谣", "folk", "吉他", "城市", "一个人", "发呆"),
        listOf("电子", "edm", "舞曲", "重低音", "车载", "animals", "faded"),
        listOf("说唱", "rap", "hip-hop", "hiphop", "humble"),
        listOf("摇滚", "rock", "beyond", "海阔天空"),
        listOf("爵士", "jazz", "咖啡馆", "下午茶", "慵懒"),
        listOf("轻音乐", "纯音乐", "钢琴", "器乐", "lofi", "lo-fi", "写代码", "学习", "专注", "雨天", "下雨天"),
        listOf("深夜", "失眠", "睡前", "独处", "治愈", "安静", "舒缓"),
        listOf("跑步", "健身", "运动", "燃", "热血", "动感"),
        listOf("清晨", "通勤", "早安", "轻快", "欢快"),
        listOf("海边", "夏天", "海面", "阳光"),
        listOf("星空", "宇宙", "夜空", "stars"),
        listOf("古风", "中国风", "戏腔"),
        listOf("二次元", "acg", "anime", "动画"),
        listOf("city pop", "citypop", "复古", "迪斯科", "disco", "浪漫"),
        listOf("粤语", "港乐", "k歌", "beyond"),
        listOf("日语", "日文", "日系", "yoasobi", "radwimps", "竹内"),
        listOf("韩语", "kpop", "k-pop", "newjeans", "女团"),
        listOf("英语", "欧美", "r&b", "rnb"),
        listOf("90年代", "1993", "1998", "怀旧", "老歌"),
        listOf("00年代", "2000", "2001", "2003", "2004", "2005", "2008"),
        listOf("80年代", "1983", "1984", "1976"),
    )

    /** 确定性概念空间向量映射：无需网络即可在评测中提供真实的语义召回信号。 */
    private fun conceptEmbed(text: String): List<Float> {
        val lower = text.lowercase()
        val dim = 32
        val vec = FloatArray(dim)
        semanticConcepts.forEachIndexed { idx, keywords ->
            var hits = 0f
            for (kw in keywords) {
                if (lower.contains(kw)) hits += 1f
            }
            if (hits > 0f) {
                vec[idx % dim] += hits
            }
        }
        // 为避免纯零向量，加入稳定的轻量字符双字哈希残差
        for (i in 0 until (lower.length - 1).coerceAtMost(80)) {
            val h = ((lower[i].code * 31 + lower[i + 1].code) and 0x7FFF) % 8
            vec[24 + h] += 0.05f
        }
        return vec.toList()
    }

    private fun buildEvalCases(): List<EvalCase> = listOf(
        EvalCase(1, "歌手+风格", "周杰伦的抒情慢歌", setOf("t_jay_qingtian", "t_jay_yequ")),
        EvalCase(2, "歌手+风格", "Taylor Swift 流行歌", setOf("t_taylor_lover", "t_taylor_shake")),
        EvalCase(3, "无空格中文", "适合下雨天写代码听的纯音乐", setOf("t_einaudi_nuvole", "t_sakamoto_merry", "t_lofi_rain")),
        EvalCase(4, "无空格中文", "适合一个人静静发呆的民谣", setOf("t_mao_chengdu", "t_zhao_chengdu")),
        EvalCase(5, "场景情绪", "深夜失眠治愈系安静歌曲", setOf("t_einaudi_nuvole", "t_mao_chengdu", "t_faye_hongdou")),
        EvalCase(6, "场景情绪", "健身房跑步燃曲", setOf("t_garrix_animals", "t_yoasobi_idol", "t_weeknd_blinding", "t_jay_nunchucks")),
        EvalCase(7, "场景情绪", "清晨通勤轻快歌曲", setOf("t_crowd_morning", "t_haomeimei_happy", "t_newjeans_hype")),
        EvalCase(8, "场景情绪", "车载重低音电音舞曲", setOf("t_garrix_animals", "t_walker_faded")),
        EvalCase(9, "场景情绪", "爵士咖啡馆下午茶", setOf("t_norah_come", "t_evans_waltz")),
        EvalCase(10, "年代过滤", "90年代香港经典粤语老歌", setOf("t_beyond_haikuo")),
        EvalCase(11, "年代过滤", "00年代华语流行回忆", setOf("t_jay_qingtian", "t_jay_yequ", "t_jj_jiangnan")),
        EvalCase(12, "年代过滤", "80年代复古迪斯科city pop", setOf("t_takeuchi_plastic", "t_abbas_disco")),
        EvalCase(13, "年代过滤", "90年代华语经典情歌", setOf("t_jacky_wenbie", "t_faye_hongdou")),
        EvalCase(14, "语种过滤", "温柔的日语动画歌曲", setOf("t_radwimps_zenzen", "t_yoasobi_idol")),
        EvalCase(15, "语种过滤", "欧美英文R&B", setOf("t_weeknd_blinding", "t_frank_pink")),
        EvalCase(16, "语种过滤", "韩语女团动感舞曲", setOf("t_newjeans_hype")),
        EvalCase(17, "语种过滤", "粤语伤感抒情歌", setOf("t_eason_k歌")),
        EvalCase(18, "排除项", "周杰伦的歌 不要说唱", setOf("t_jay_qingtian", "t_jay_yequ"), forbiddenIds = setOf("t_jay_nunchucks")),
        EvalCase(19, "排除项", "华语流行 不要周杰伦", setOf("t_jj_jiangnan", "t_faye_hongdou", "t_jacky_wenbie"), forbiddenIds = setOf("t_jay_qingtian", "t_jay_yequ", "t_jay_nunchucks")),
        EvalCase(20, "排除项", "适合学习写代码的音乐 不要电音", setOf("t_einaudi_nuvole", "t_sakamoto_merry", "t_lofi_rain"), forbiddenIds = setOf("t_garrix_animals", "t_walker_faded")),
        EvalCase(21, "排除项", "安静舒缓的歌 不要纯音乐", setOf("t_mao_chengdu", "t_zhao_chengdu", "t_faye_hongdou"), forbiddenIds = setOf("t_einaudi_nuvole", "t_sakamoto_merry", "t_lofi_rain", "t_evans_waltz")),
        EvalCase(22, "排除项", "00年代华语歌 不要林俊杰", setOf("t_jay_qingtian", "t_jay_yequ"), forbiddenIds = setOf("t_jj_jiangnan")),
        EvalCase(23, "排除项", "英文流行舞曲 without rock", setOf("t_taylor_shake"), forbiddenIds = setOf("t_beyond_haikuo", "t_escape_star", "t_radwimps_zenzen")),
        EvalCase(24, "歌词语义", "关于夜空中星空和宇宙的歌", setOf("t_escape_star", "t_coldplay_sky")),
        EvalCase(25, "歌词语义", "歌词里有海面和夏天的清新歌", setOf("t_haomeimei_happy")),
        EvalCase(26, "歌词语义", "吃早餐和晨之美的元气歌", setOf("t_crowd_morning")),
        EvalCase(27, "风格别名", "lofi hip hop study beats", setOf("t_lofi_rain")),
        EvalCase(28, "风格别名", "来点city pop复古浪漫", setOf("t_takeuchi_plastic")),
        EvalCase(29, "风格别名", "ACG二次元燃曲", setOf("t_yoasobi_idol")),
        EvalCase(
            id = 30,
            category = "多轮追问",
            query = "想听民谣",
            expectedTop5Ids = setOf("t_mao_chengdu", "t_zhao_chengdu", "t_haomeimei_happy"),
            followUpQuery = "不要伤感 换欢快一点",
            expectedAfterFollowUpIds = setOf("t_haomeimei_happy", "t_crowd_morning"),
            forbiddenAfterFollowUpIds = setOf("t_mao_chengdu", "t_jay_yequ", "t_eason_k歌"),
        ),
    )

    @Test
    fun `30-query benchmark achieves target Recall@5, MRR, NDCG@5 and zero exclusion violations`() = runTest {
        val dir = newTempDir()
        val library = sampleLibrary()
        val catalog = sampleCatalog()

        val profileStore = SongProfileStore(dirProvider = { dir.absolutePath })
        profileStore.putAllForTest(library.mapNotNull { it.profile })

        val docs = library.map { spec ->
            LibraryVectorIndex.Doc(
                track = spec.toTrack(),
                source = spec.source,
                detail = spec.detail,
                tags = spec.tags,
                year = spec.year,
                lyricsSnippet = AiDocText.cleanLyricsSnippet(spec.lyrics),
            )
        }
        val config = AiConfig(
            enabled = true,
            provider = AiProviderType.OPENAI,
            apiKey = "sk-eval-test",
            aiSearchEnabled = true,
            embeddingModel = "text-embedding-3-small",
            songProfilingEnabled = false,
        )

        val vectorIndex = LibraryVectorIndex(
            dirProvider = { dir.absolutePath },
            profileStore = profileStore,
            configProvider = { config },
            embedder = { texts, _ -> Result.success(texts.map(::conceptEmbed)) },
            docsCollector = {
                LibraryVectorIndex.CollectResult(
                    docs = docs,
                    localKeys = docs.mapTo(HashSet()) { AiIndexKeys.of(it.track) },
                    remoteKeys = emptySet(),
                    localScanOk = true,
                )
            },
        )
        vectorIndex.syncOnce()
        assertEquals(library.size, vectorIndex.size())

        val engine = AiSearchEngine(
            vectorIndex = vectorIndex,
            profileStore = profileStore,
            styleCatalogProvider = { catalog },
            candidatesCollector = { _, _, _, _ ->
                library.map { spec ->
                    AiSearchEngine.Candidate(
                        track = spec.toTrack(),
                        source = spec.source,
                        detail = spec.detail,
                        extraTags = spec.tags.toMutableSet(),
                        year = spec.year,
                        lyricsSnippet = AiDocText.cleanLyricsSnippet(spec.lyrics),
                    )
                }
            },
            llmRequester = { _, _, _, _ -> null }, // 纯本地规则 + 分词 + 向量索引评测，保证100%可复现
            embedder = { texts, _ -> Result.success(texts.map(::conceptEmbed)) },
            accountScopeProvider = { "eval-scope" },
        )

        val cases = buildEvalCases()
        assertEquals(30, cases.size)

        var recall5Sum = 0.0
        var mrrSum = 0.0
        var ndcg5Sum = 0.0
        var exclusionViolations = 0
        val reportLines = ArrayList<String>()

        for (case in cases) {
            val res = engine.search(case.query, emptyList(), config = config, includeOnline = true)
            val evaluatedRes = if (case.followUpQuery != null) {
                val turn = res.toSearchTurn()
                engine.search(case.followUpQuery, emptyList(), config = config, includeOnline = true, history = listOf(turn))
            } else {
                res
            }
            val expectedIds = if (case.followUpQuery != null) case.expectedAfterFollowUpIds else case.expectedTop5Ids
            val forbiddenIds = if (case.followUpQuery != null) case.forbiddenAfterFollowUpIds else case.forbiddenIds

            val allReturnedIds = evaluatedRes.hits.map { it.track.id }
            val top5 = allReturnedIds.take(5)

            val hitInTop5 = top5.any { it in expectedIds }
            if (hitInTop5) recall5Sum += 1.0

            val firstRelevantRank = allReturnedIds.indexOfFirst { it in expectedIds }
            val rr = if (firstRelevantRank >= 0) 1.0 / (firstRelevantRank + 1) else 0.0
            mrrSum += rr

            var dcg = 0.0
            top5.forEachIndexed { idx, id ->
                if (id in expectedIds) {
                    dcg += 1.0 / (ln((idx + 2).toDouble()) / ln(2.0))
                }
            }
            var idcg = 0.0
            val idealCount = minOf(5, expectedIds.size)
            for (idx in 0 until idealCount) {
                idcg += 1.0 / (ln((idx + 2).toDouble()) / ln(2.0))
            }
            val ndcg5 = if (idcg > 0.0) dcg / idcg else 0.0
            ndcg5Sum += ndcg5

            val violations = allReturnedIds.count { it in forbiddenIds }
            exclusionViolations += violations

            reportLines += "#${case.id.toString().padStart(2, '0')} [${case.category}] '${case.query}'" +
                (case.followUpQuery?.let { " -> '$it'" } ?: "") +
                " | top3=${top5.take(3)} | RR=${"%.2f".format(rr)} | NDCG@5=${"%.2f".format(ndcg5)} | viol=$violations"
        }

        val recallAt5 = recall5Sum / cases.size
        val mrr = mrrSum / cases.size
        val ndcgAt5 = ndcg5Sum / cases.size

        println("=== AI Search 30-Query Evaluation Report ===")
        reportLines.forEach(::println)
        println("Summary: Recall@5=${"%.3f".format(recallAt5)}, MRR=${"%.3f".format(mrr)}, NDCG@5=${"%.3f".format(ndcgAt5)}, ExclusionViolations=$exclusionViolations")

        assertEquals(0, exclusionViolations, "Excluded items must never appear in results:\n${reportLines.joinToString("\n")}")
        assertTrue(recallAt5 >= 0.90, "Expected Recall@5 >= 0.90, actual=$recallAt5\n${reportLines.joinToString("\n")}")
        assertTrue(mrr >= 0.80, "Expected MRR >= 0.80, actual=$mrr\n${reportLines.joinToString("\n")}")
        assertTrue(ndcgAt5 >= 0.70, "Expected NDCG@5 >= 0.70, actual=$ndcgAt5\n${reportLines.joinToString("\n")}")
    }

    @Test
    fun `chinese query tokenizer splits unspaced queries and match reasons populate UI formatting`() = runTest {
        val dir = newTempDir()
        val library = sampleLibrary()
        val catalog = sampleCatalog()
        val profileStore = SongProfileStore(dirProvider = { dir.absolutePath })
        profileStore.putAllForTest(library.mapNotNull { it.profile })

        val config = AiConfig(
            enabled = true,
            provider = AiProviderType.OPENAI,
            apiKey = "sk-reason-test",
            aiSearchEnabled = true,
            embeddingModel = "text-embedding-3-small",
        )
        val vectorIndex = LibraryVectorIndex(
            dirProvider = { dir.absolutePath },
            profileStore = profileStore,
            configProvider = { config },
            embedder = { texts, _ -> Result.success(texts.map(::conceptEmbed)) },
            docsCollector = { LibraryVectorIndex.CollectResult(emptyList(), emptySet(), emptySet(), true) },
        )
        val engine = AiSearchEngine(
            vectorIndex = vectorIndex,
            profileStore = profileStore,
            styleCatalogProvider = { catalog },
            candidatesCollector = { _, _, _, _ ->
                library.take(4).map { spec ->
                    AiSearchEngine.Candidate(
                        track = spec.toTrack(),
                        source = spec.source,
                        detail = spec.detail,
                        extraTags = spec.tags.toMutableSet(),
                        year = spec.year,
                    )
                }
            },
            llmRequester = { _, _, _, _ -> null },
            embedder = { texts, _ -> Result.success(texts.map(::conceptEmbed)) },
            accountScopeProvider = { "reason-scope" },
        )

        val tokenized = engine.tokenizeQuery("适合下雨天听的温柔民谣")
        assertTrue("下雨天" in tokenized.phrases)
        assertTrue("温柔" in tokenized.bigrams)
        assertTrue("民谣" in tokenized.bigrams)

        val result = engine.search("周杰伦的抒情歌 不要说唱", emptyList(), config = config)
        assertTrue("说唱" in result.intent.excludeTerms)
        assertFalse(result.hits.any { it.track.id == "t_jay_nunchucks" })

        val topHit = result.hits.firstOrNull()
        assertNotNull(topHit)
        assertTrue(topHit.matchedArtists.isNotEmpty())
        assertTrue(topHit.matchedStyles.isNotEmpty())
        assertNotNull(topHit.semanticSimilarity)

        val supporting = formatAiHitSupportingText(topHit, AiStringsZh)
        val badge = formatAiHitSemanticBadge(topHit, AiStringsZh)
        val intentText = formatAiIntentSummary(result.intent, AiStringsZh)

        assertTrue(supporting.contains("歌手命中"))
        assertTrue(supporting.contains("风格命中"))
        assertNotNull(badge)
        assertTrue(badge.contains("语义相似度"))
        assertTrue(intentText.contains("排除: 说唱"))

        // 验证以歌搜歌（Song-to-Song）：「类似夜曲的歌」抽取参考曲目并召回相近风格/情绪曲目
        val s2sResult = engine.search("类似夜曲的歌", emptyList(), config = config)
        assertTrue("夜曲" in s2sResult.intent.referenceTracks)
        assertTrue(s2sResult.hits.isNotEmpty())
        assertTrue(formatAiIntentSummary(s2sResult.intent, AiStringsZh).contains("相似参考"))
    }
}
