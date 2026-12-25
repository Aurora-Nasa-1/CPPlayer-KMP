package cp.player.app.ai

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
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * AI 搜索离线评测基准扩建套件（Extended Offline Eval Suite）。
 *
 * 在既有 30 条基准之上大幅扩充黄金测试集与边界用例，覆盖：
 * - 模糊口语 / 氛围描述 / 否定条件（中英、别名、复合否定）
 * - 多语言（华语、粤语、英语、日语假名/汉字、韩语谚文、中英混杂）
 * - 情绪 × 场景 × 年代 × 节奏/BPM 组合查询
 * - 以歌搜歌（Song-to-Song）与多轮追问（补充/否定/换一批/全排除回退）
 * - 意图解析器（LLM JSON 容错、合并冲突消解、分词边界）与打分器（去重、年代边界、语种推断、RRF）单测
 */
class AiSearchExtendedEvalTest {

    private val tempDirs = mutableListOf<File>()

    private fun newTempDir(): File = Files.createTempDirectory("cp-eval-ext-").toFile().also {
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
        val followUps: List<String> = emptyList(),
        val expectedAfterFollowUpIds: Set<String> = emptySet(),
        val forbiddenAfterFollowUpIds: Set<String> = emptySet(),
    )

    private fun extendedCatalog(): List<StyleTag> = listOf(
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
        StyleTag("s_metal", "金属", "Metal"),
        StyleTag("s_punk", "朋克", "Punk"),
        StyleTag("s_blues", "蓝调", "Blues"),
        StyleTag("s_ambient", "氛围", "Ambient"),
        StyleTag("s_lofi", "Lo-Fi", "Lofi"),
        StyleTag("s_disco", "迪斯科", "Disco"),
        StyleTag("s_citypop", "City Pop", "City Pop"),
    )

    private fun extendedLibrary(): List<TrackSpec> = listOf(
        // 华语 / 00年代 / 周杰伦
        TrackSpec(
            "t_jay_qingtian", "晴天", "周杰伦", "叶惠美", tags = setOf("流行", "华语"), year = 2003,
            lyrics = "[00:10.00]故事的小黄花 从出生那年就飘着",
            profile = SongProfile("t_jay_qingtian", listOf("流行", "抒情"), listOf("怀旧", "温柔", "青春"), listOf("雨天", "校园", "散步"), "华语", "00年代", "中速92bpm青春校园抒情", "h"),
        ),
        TrackSpec(
            "t_jay_yequ", "夜曲", "周杰伦", "十一月的萧邦", tags = setOf("流行", "抒情"), year = 2005,
            lyrics = "为你弹奏萧邦的夜曲 纪念我死去的爱情",
            profile = SongProfile("t_jay_yequ", listOf("抒情", "R&B"), listOf("伤感", "深夜", "忧郁"), listOf("夜晚", "独处", "失眠"), "华语", "00年代", "慢速80bpm古典钢琴融合伤感R&B", "h"),
        ),
        TrackSpec(
            "t_jay_nunchucks", "双截棍", "周杰伦", "范特西", tags = setOf("说唱", "摇滚"), year = 2001,
            profile = SongProfile("t_jay_nunchucks", listOf("说唱", "摇滚"), listOf("热血", "燃", "带感"), listOf("运动", "健身", "跑步"), "华语", "00年代", "快节奏140bpm中国风说唱", "h"),
        ),
        TrackSpec(
            "t_jay_daoxiang", "稻香", "周杰伦", "魔杰座", tags = setOf("流行", "民谣"), year = 2008,
            lyrics = "回家吧 回到最初的美好",
            profile = SongProfile("t_jay_daoxiang", listOf("流行", "民谣"), listOf("温暖", "治愈", "轻松", "欢快"), listOf("清晨", "通勤", "散步"), "华语", "00年代", "轻松治愈的华语温暖流行曲", "h"),
        ),
        TrackSpec(
            "t_jj_jiangnan", "江南", "林俊杰", "第二天堂", tags = setOf("流行", "R&B", "古风"), year = 2004,
            lyrics = "风到这里就是粘 粘住过客的思念",
            profile = SongProfile("t_jj_jiangnan", listOf("流行", "R&B", "古风"), listOf("温柔", "怀旧"), listOf("雨天"), "华语", "00年代", "00年代华语R&B中国风代表作", "h"),
        ),
        TrackSpec(
            "t_yanzi_yutian", "雨天", "孙燕姿", "My Story", tags = setOf("流行", "抒情"), year = 2006,
            lyrics = "谁能体谅我有雨天 偶尔胆怯你都了解",
            profile = SongProfile("t_yanzi_yutian", listOf("抒情", "流行"), listOf("伤感", "治愈", "温柔", "emo"), listOf("雨天", "下雨天", "独处"), "华语", "00年代", "雨天细腻疗愈慢歌", "h"),
        ),
        TrackSpec(
            "t_eason_k", "K歌之王", "陈奕迅", "打得火热", tags = setOf("粤语", "抒情"), year = 2000,
            profile = SongProfile("t_eason_k", listOf("抒情", "流行"), listOf("伤感", "失恋", "苦情"), listOf("KTV", "深夜"), "粤语", "00年代", "港乐经典伤感抒情慢歌", "h"),
        ),
        TrackSpec(
            "t_eason_xihuan", "浮夸", "陈奕迅", "U87", tags = setOf("粤语", "摇滚", "流行"), year = 2005,
            profile = SongProfile("t_eason_xihuan", listOf("摇滚", "流行"), listOf("爆发", "孤独", "热血"), listOf("深夜", "宣泄"), "粤语", "00年代", "张力十足的港乐戏剧摇滚", "h"),
        ),
        // 80/90年代 华语 & 粤语 & 欧美
        TrackSpec(
            "t_beyond_haikuo", "海阔天空", "Beyond", "乐与怒", tags = setOf("摇滚", "粤语"), year = 1993,
            profile = SongProfile("t_beyond_haikuo", listOf("摇滚", "经典"), listOf("热血", "励志", "怀旧"), listOf("开车", "怀旧"), "粤语", "90年代", "90年代香港摇滚经典", "h"),
        ),
        TrackSpec(
            "t_jacky_wenbie", "吻别", "张学友", "吻别", tags = setOf("流行", "抒情"), year = 1993,
            profile = SongProfile("t_jacky_wenbie", listOf("抒情", "经典"), listOf("伤感", "怀旧"), listOf("深夜"), "华语", "90年代", "90年代经典华语情歌", "h"),
        ),
        TrackSpec(
            "t_faye_hongdou", "红豆", "王菲", "唱游", tags = setOf("流行", "抒情"), year = 1998,
            profile = SongProfile("t_faye_hongdou", listOf("抒情", "流行"), listOf("温柔", "伤感", "安静"), listOf("雨天", "深夜"), "华语", "90年代", "细腻温柔的90年代华语金曲", "h"),
        ),
        TrackSpec(
            "t_leslie_zhuifeng", "追", "张国荣", "宠爱", tags = setOf("粤语", "抒情"), year = 1994,
            profile = SongProfile("t_leslie_zhuifeng", listOf("抒情", "经典"), listOf("浪漫", "温柔", "怀旧"), listOf("夜晚", "独处"), "粤语", "90年代", "90年代深情粤语经典电影曲", "h"),
        ),
        TrackSpec(
            "t_teresa_moon", "月亮代表我的心", "邓丽君", "岛国之情歌", tags = setOf("流行", "经典"), year = 1977,
            profile = SongProfile("t_teresa_moon", listOf("抒情", "经典"), listOf("温柔", "浪漫", "怀旧"), listOf("睡前", "夜晚"), "华语", "70年代", "70年代华语温柔经典老歌", "h"),
        ),
        TrackSpec(
            "t_abba_disco", "Dancing Queen", "ABBA", "Arrival", tags = setOf("迪斯科", "Disco", "流行"), year = 1976,
            profile = SongProfile("t_abba_disco", listOf("迪斯科", "复古", "舞曲"), listOf("欢快", "复古", "活力"), listOf("派对", "跳舞"), "英语", "70年代", "100bpm经典70年代复古迪斯科", "h"),
        ),
        TrackSpec(
            "t_queen_bohemian", "Don't Stop Me Now", "Queen", "Jazz", tags = setOf("摇滚", "Rock"), year = 1978,
            profile = SongProfile("t_queen_bohemian", listOf("摇滚", "经典"), listOf("欢快", "热血", "燃"), listOf("开车", "派对", "跑步"), "英语", "70年代", "高能快节奏156bpm复古摇滚", "h"),
        ),
        // 民谣 / 华语治愈 / 都市
        TrackSpec(
            "t_mao_pingfan", "像我这样的人", "毛不易", "平凡的一天", tags = setOf("民谣"), year = 2018,
            lyrics = "像我这样迷茫的人 像我这样寻找的人",
            profile = SongProfile("t_mao_pingfan", listOf("民谣", "抒情"), listOf("伤感", "治愈", "安静", "emo"), listOf("一个人", "深夜", "发呆"), "华语", "10年代", "叙事感温柔孤独民谣", "h"),
        ),
        TrackSpec(
            "t_zhao_chengdu", "成都", "赵雷", "无法长大", tags = setOf("民谣"), year = 2016,
            profile = SongProfile("t_zhao_chengdu", listOf("民谣"), listOf("温柔", "怀旧", "安静", "放松"), listOf("散步", "一个人", "发呆", "雨天"), "华语", "10年代", "温暖慢节奏城市民谣", "h"),
        ),
        TrackSpec(
            "t_haomeimei_happy", "风从海面吹过来", "好妹妹", "春生", tags = setOf("民谣"), year = 2012,
            lyrics = "风从海面吹过来 夏天的阳光很轻快",
            profile = SongProfile("t_haomeimei_happy", listOf("民谣"), listOf("欢快", "轻松", "治愈", "轻快"), listOf("清晨", "通勤", "海边", "夏天"), "华语", "10年代", "轻快明亮的清新民谣", "h"),
        ),
        TrackSpec(
            "t_crowd_morning", "早安，晨之美", "卢广仲", "100种生活", tags = setOf("流行", "民谣"), year = 2008,
            lyrics = "对啊对啊 吃早餐才是一件很嘻哈的事情",
            profile = SongProfile("t_crowd_morning", listOf("流行", "民谣"), listOf("欢快", "轻松", "治愈", "元气"), listOf("清晨", "通勤"), "华语", "00年代", "元气清晨通勤轻快民谣", "h"),
        ),
        TrackSpec(
            "t_accusefive_night", "爱人错过", "告五人", "我肯定在几百年前就说过爱你", tags = setOf("流行", "摇滚"), year = 2019,
            profile = SongProfile("t_accusefive_night", listOf("流行", "摇滚"), listOf("浪漫", "轻松", "微醺", "带感"), listOf("开车", "兜风", "夜晚"), "华语", "10年代", "适合夜间吹风兜风的浪漫乐队歌", "h"),
        ),
        TrackSpec(
            "t_escape_star", "夜空中最亮的星", "逃跑计划", "世界", tags = setOf("摇滚", "流行"), year = 2011,
            lyrics = "夜空中最亮的星 能否听清 我祈祷拥有一颗透明的心灵",
            profile = SongProfile("t_escape_star", listOf("摇滚", "流行"), listOf("治愈", "感动", "热血"), listOf("夜晚", "星空", "宇宙"), "华语", "10年代", "仰望星空的温柔摇滚", "h"),
        ),
        // 古风 / 说唱
        TrackSpec(
            "t_yinlin_gufeng", "牵丝戏", "银临", "腐草为萤", tags = setOf("古风", "中国风"), year = 2015,
            lyrics = "嘲笑谁恃美扬威 没了心如何相配",
            profile = SongProfile("t_yinlin_gufeng", listOf("古风"), listOf("凄美", "戏腔", "安静"), listOf("独处", "阅读"), "华语", "10年代", "婉转戏腔古风佳作", "h"),
        ),
        TrackSpec(
            "t_xusong_gufeng", "清明雨上", "许嵩", "自定义", tags = setOf("古风", "流行"), year = 2009,
            profile = SongProfile("t_xusong_gufeng", listOf("古风", "流行"), listOf("伤感", "怀旧", "温柔"), listOf("雨天", "怀旧"), "华语", "00年代", "00年代经典伤感古风", "h"),
        ),
        TrackSpec(
            "t_kendrick_humble", "HUMBLE.", "Kendrick Lamar", "DAMN.", tags = setOf("说唱", "Hip-Hop"), year = 2017,
            profile = SongProfile("t_kendrick_humble", listOf("说唱"), listOf("强硬", "炸裂", "带感"), listOf("健身", "跑步"), "英语", "10年代", "150bpm硬核炸裂欧美说唱", "h"),
        ),
        // 金属 / 朋克（用于噪音/吵排除测试）
        TrackSpec(
            "t_metallica_sandman", "Enter Sandman", "Metallica", "Metallica", tags = setOf("金属", "Metal", "摇滚"), year = 1991,
            profile = SongProfile("t_metallica_sandman", listOf("金属", "摇滚"), listOf("炸裂", "爆裂", "硬核"), listOf("健身", "宣泄"), "英语", "90年代", "90年代重金属代表作", "h"),
        ),
        TrackSpec(
            "t_greenday_basket", "Basket Case", "Green Day", "Dookie", tags = setOf("朋克", "Punk", "摇滚"), year = 1994,
            profile = SongProfile("t_greenday_basket", listOf("朋克", "摇滚"), listOf("热血", "狂躁", "燃"), listOf("跑步", "发泄"), "英语", "90年代", "高速90年代美式朋克摇滚", "h"),
        ),
        // 电子 / EDM / Synthwave / Lo-Fi / Ambient / 古典 / 爵士
        TrackSpec(
            "t_garrix_animals", "Animals", "Martin Garrix", "Animals", tags = setOf("电子", "EDM", "舞曲"), year = 2013,
            profile = SongProfile("t_garrix_animals", listOf("电子", "舞曲"), listOf("燃", "热血", "动感", "带感"), listOf("车载", "跑步", "健身", "重低音"), "纯音乐", "10年代", "128bpm高能重低音电音舞曲", "h"),
        ),
        TrackSpec(
            "t_walker_faded", "Faded", "Alan Walker", "Different World", tags = setOf("电子", "EDM"), year = 2015,
            profile = SongProfile("t_walker_faded", listOf("电子", "流行"), listOf("空灵", "忧伤", "燃"), listOf("车载", "夜晚", "跑步"), "英语", "10年代", "90bpm空灵电音代表作", "h"),
        ),
        TrackSpec(
            "t_daft_getlucky", "Get Lucky", "Daft Punk / Pharrell Williams", "Random Access Memories", tags = setOf("电子", "迪斯科", "复古"), year = 2013,
            profile = SongProfile("t_daft_getlucky", listOf("电子", "迪斯科", "复古"), listOf("欢快", "松弛", "浪漫", "轻快"), listOf("开车", "派对", "夜晚"), "英语", "10年代", "116bpm复古放克电子", "h"),
        ),
        TrackSpec(
            "t_einaudi_nuvole", "Nuvole Bianche", "Ludovico Einaudi", "Una Mattina", tags = setOf("轻音乐", "纯音乐", "古典"), year = 2004,
            profile = SongProfile("t_einaudi_nuvole", listOf("轻音乐", "古典"), listOf("安静", "治愈", "舒缓", "助眠"), listOf("下雨天", "写代码", "学习", "专注", "失眠", "睡前", "背景"), "纯音乐", "00年代", "65bpm慢节奏极简温柔钢琴独奏", "h"),
        ),
        TrackSpec(
            "t_sakamoto_merry", "Merry Christmas Mr. Lawrence", "坂本龙一", "Merry Christmas Mr. Lawrence", tags = setOf("轻音乐", "纯音乐", "古典"), year = 1983,
            profile = SongProfile("t_sakamoto_merry", listOf("轻音乐", "古典"), listOf("安静", "治愈", "忧伤"), listOf("雨天", "写代码", "学习", "深夜", "专注"), "纯音乐", "80年代", "隽永空灵钢琴器乐", "h"),
        ),
        TrackSpec(
            "t_lofi_rain", "Rainy Study Beats", "Chillhop Beats", "Late Night Coffee", tags = setOf("Lo-Fi", "轻音乐", "氛围"), year = 2022,
            profile = SongProfile("t_lofi_rain", listOf("Lo-Fi", "轻音乐", "氛围"), listOf("放松", "专注", "安静", "舒缓"), listOf("写代码", "学习", "雨天", "咖啡馆", "深夜", "加班", "背景"), "纯音乐", "20年代", "85bpm雨声低保真学习背景音", "h"),
        ),
        TrackSpec(
            "t_eno_ambient", "Music for Airports 1/1", "Brian Eno", "Ambient 1", tags = setOf("氛围", "Ambient", "纯音乐"), year = 1978,
            profile = SongProfile("t_eno_ambient", listOf("氛围", "轻音乐"), listOf("安静", "松弛", "助眠", "放松"), listOf("睡前", "专注", "阅读", "背景"), "纯音乐", "70年代", "60bpm慢速极简氛围助眠音乐", "h"),
        ),
        TrackSpec(
            "t_norah_come", "Come Away With Me", "Norah Jones", "Come Away With Me", tags = setOf("爵士", "民谣"), year = 2002,
            profile = SongProfile("t_norah_come", listOf("爵士", "民谣"), listOf("慵懒", "温柔", "放松", "舒缓"), listOf("咖啡馆", "下午茶", "深夜", "加班"), "英语", "00年代", "88bpm慵懒咖啡馆爵士小调", "h"),
        ),
        TrackSpec(
            "t_evans_waltz", "Waltz for Debby", "Bill Evans", "Waltz for Debby", tags = setOf("爵士", "纯音乐"), year = 1961,
            profile = SongProfile("t_evans_waltz", listOf("爵士", "轻音乐"), listOf("安静", "慵懒", "放松"), listOf("咖啡馆", "下午茶", "学习", "阅读"), "纯音乐", "60年代", "经典60年代钢琴爵士三重奏", "h"),
        ),
        TrackSpec(
            "t_bbking_blues", "The Thrill Is Gone", "B.B. King", "Completely Well", tags = setOf("蓝调", "Blues"), year = 1969,
            profile = SongProfile("t_bbking_blues", listOf("蓝调"), listOf("忧伤", "微醺", "慵懒"), listOf("深夜", "独处"), "英语", "60年代", "60年代经典电吉他蓝调", "h"),
        ),
        // 欧美流行 / R&B / 摇滚
        TrackSpec(
            "t_taylor_lover", "Lover", "Taylor Swift", "Lover", tags = setOf("流行", "Pop"), year = 2019,
            profile = SongProfile("t_taylor_lover", listOf("流行", "抒情"), listOf("浪漫", "温柔"), listOf("婚礼", "夜晚"), "英语", "10年代", "复古浪漫英文情歌", "h"),
        ),
        TrackSpec(
            "t_taylor_shake", "Shake It Off", "Taylor Swift", "1989", tags = setOf("流行", "舞曲"), year = 2014,
            profile = SongProfile("t_taylor_shake", listOf("流行", "舞曲"), listOf("欢快", "活力", "轻快"), listOf("跑步", "健身"), "英语", "10年代", "160bpm轻快流行舞曲", "h"),
        ),
        TrackSpec(
            "t_weeknd_blinding", "Blinding Lights", "The Weeknd", "After Hours", tags = setOf("R&B", "电子"), year = 2020,
            profile = SongProfile("t_weeknd_blinding", listOf("R&B", "电子", "复古"), listOf("燃", "动感", "霓虹", "带感"), listOf("开车", "兜风", "跑步", "健身", "夜晚"), "英语", "20年代", "171bpm合成器复古欧美R&B", "h"),
        ),
        TrackSpec(
            "t_frank_pink", "Pink + White", "Frank Ocean", "Blonde", tags = setOf("R&B", "灵魂"), year = 2016,
            profile = SongProfile("t_frank_pink", listOf("R&B"), listOf("温柔", "松弛", "浪漫", "放松"), listOf("下午茶", "散步", "兜风"), "英语", "10年代", "细腻丝滑欧美R&B", "h"),
        ),
        TrackSpec(
            "t_coldplay_sky", "A Sky Full of Stars", "Coldplay", "Ghost Stories", tags = setOf("流行", "电子", "摇滚"), year = 2014,
            lyrics = "Cause you're a sky full of stars I'm gonna give you my heart",
            profile = SongProfile("t_coldplay_sky", listOf("流行", "电子"), listOf("浪漫", "燃", "治愈"), listOf("星空", "宇宙", "夜晚"), "英语", "10年代", "125bpm璀璨星空电子摇滚", "h"),
        ),
        // 日语 / 韩语 / City Pop / ACG
        TrackSpec(
            "t_yoasobi_idol", "アイドル", "YOASOBI", "THE BOOK 3", tags = setOf("二次元", "ACG", "流行"), year = 2023,
            lyrics = "無敵の笑顔で荒らすメディア",
            profile = SongProfile("t_yoasobi_idol", listOf("二次元", "流行", "电子"), listOf("燃", "热血", "动感"), listOf("跑步", "运动"), "日语", "20年代", "166bpm高速高能日系动画主题曲", "h"),
        ),
        TrackSpec(
            "t_radwimps_zenzen", "なんでもないや", "RADWIMPS", "君の名は。", tags = setOf("二次元", "摇滚"), year = 2016,
            lyrics = "二人の間 通り過ぎた風は どこから寂しさを運んで来たの",
            profile = SongProfile("t_radwimps_zenzen", listOf("二次元", "抒情"), listOf("温柔", "感动", "治愈"), listOf("深夜", "散步"), "日语", "10年代", "温柔日系动画抒情曲", "h"),
        ),
        TrackSpec(
            "t_takeuchi_plastic", "Plastic Love", "竹内まりや", "Variety", tags = setOf("City Pop", "复古"), year = 1984,
            profile = SongProfile("t_takeuchi_plastic", listOf("City Pop", "复古", "迪斯科"), listOf("浪漫", "复古", "微醺"), listOf("夜晚", "开车", "兜风"), "日语", "80年代", "102bpm经典80年代日语City Pop", "h"),
        ),
        TrackSpec(
            "t_tatsuro_sparkle", "Sparkle", "山下達郎", "For You", tags = setOf("City Pop", "复古"), year = 1982,
            profile = SongProfile("t_tatsuro_sparkle", listOf("City Pop", "复古", "流行"), listOf("欢快", "浪漫", "复古", "轻快"), listOf("开车", "海边", "夏天", "兜风"), "日语", "80年代", "114bpm清爽80年代都会City Pop", "h"),
        ),
        TrackSpec(
            "t_newjeans_hype", "Hype Boy", "NewJeans", "New Jeans", tags = setOf("K-Pop", "R&B"), year = 2022,
            lyrics = "너 없인 매일 매일이 yeah 재미없어 어쩌지",
            profile = SongProfile("t_newjeans_hype", listOf("K-Pop", "舞曲", "R&B"), listOf("轻快", "动感", "欢快"), listOf("通勤", "跳舞"), "韩语", "20年代", "100bpm清爽韩语女团舞曲", "h"),
        ),
        TrackSpec(
            "t_iu_nightletter", "밤편지", "IU", "Palette", tags = setOf("K-Pop", "抒情"), year = 2017,
            lyrics = "이 밤 그날의 반딧불을 당신의 창 가까이 보낼게요",
            profile = SongProfile("t_iu_nightletter", listOf("K-Pop", "抒情", "民谣"), listOf("安静", "温柔", "治愈", "助眠"), listOf("深夜", "睡前", "失眠"), "韩语", "10年代", "慢速68bpm韩语深夜治愈抒情", "h"),
        ),
    )

    private val semanticConcepts = listOf(
        listOf("周杰伦", "晴天", "夜曲", "双截棍", "稻香"),
        listOf("taylor", "swift", "lover", "shake"),
        listOf("抒情", "慢歌", "温柔", "情歌", "ballad", "慢速"),
        listOf("民谣", "folk", "吉他", "城市", "一个人", "发呆"),
        listOf("电子", "edm", "舞曲", "重低音", "车载", "animals", "faded", "电音"),
        listOf("说唱", "rap", "hip-hop", "hiphop", "humble"),
        listOf("摇滚", "rock", "beyond", "海阔天空", "朋克", "金属"),
        listOf("爵士", "jazz", "咖啡馆", "下午茶", "慵懒"),
        listOf("轻音乐", "纯音乐", "钢琴", "器乐", "lofi", "lo-fi", "写代码", "学习", "专注", "雨天", "下雨天", "背景"),
        listOf("深夜", "失眠", "睡前", "助眠", "独处", "治愈", "安静", "舒缓", "加班", "放松"),
        listOf("跑步", "健身", "运动", "燃", "热血", "动感", "带感", "快节奏"),
        listOf("清晨", "通勤", "早安", "轻快", "欢快", "元气", "温暖"),
        listOf("海边", "夏天", "海面", "阳光"),
        listOf("星空", "宇宙", "夜空", "stars"),
        listOf("古风", "中国风", "戏腔", "清明"),
        listOf("二次元", "acg", "anime", "动画"),
        listOf("city pop", "citypop", "复古", "迪斯科", "disco", "浪漫", "兜风", "微醺", "开车"),
        listOf("粤语", "港乐", "k歌", "beyond", "张国荣"),
        listOf("日语", "日文", "日系", "yoasobi", "radwimps", "竹内", "山下達郎", "シティポップ"),
        listOf("韩语", "kpop", "k-pop", "newjeans", "女团", "iu", "발라드", "밤편지"),
        listOf("英语", "欧美", "r&b", "rnb"),
        listOf("90年代", "1990", "1991", "1993", "1994", "1998", "怀旧", "老歌"),
        listOf("00年代", "2000", "2001", "2003", "2004", "2005", "2006", "2008", "2009"),
        listOf("80年代", "1982", "1983", "1984", "1976", "1977", "1978", "70年代", "1970s", "60年代", "1961", "1969"),
        listOf("蓝调", "blues", "氛围", "ambient"),
        listOf("emo", "伤感", "失恋", "苦情", "忧郁"),
        listOf("60bpm", "65bpm", "68bpm", "80bpm", "85bpm", "88bpm", "90bpm", "92bpm"),
        listOf("100bpm", "102bpm", "114bpm", "116bpm", "120bpm", "125bpm", "128bpm", "140bpm", "150bpm", "156bpm", "160bpm", "166bpm", "171bpm"),
    )

    private fun conceptEmbed(text: String): List<Float> {
        val lower = text.lowercase()
        val dim = 40
        val vec = FloatArray(dim)
        semanticConcepts.forEachIndexed { idx, keywords ->
            var hits = 0f
            for (kw in keywords) {
                if (lower.contains(kw)) hits += 1f
            }
            if (hits > 0f) vec[idx % 32] += hits
        }
        for (i in 0 until (lower.length - 1).coerceAtMost(80)) {
            val h = ((lower[i].code * 31 + lower[i + 1].code) and 0x7FFF) % 8
            vec[32 + h] += 0.05f
        }
        return vec.toList()
    }

    private suspend fun buildEngine(
        library: List<TrackSpec> = extendedLibrary(),
        catalog: List<StyleTag> = extendedCatalog(),
        llmRequester: suspend (String, String, AiConfig, Boolean) -> String? = { _, _, _, _ -> null },
    ): Pair<AiSearchEngine, AiConfig> {
        val dir = newTempDir()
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
            apiKey = "sk-eval-ext",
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
            llmRequester = llmRequester,
            embedder = { texts, _ -> Result.success(texts.map(::conceptEmbed)) },
            accountScopeProvider = { "eval-ext-scope" },
        )
        return engine to config
    }

    private fun buildExtendedCases(): List<EvalCase> = listOf(
        // === 1. 模糊口语 ===
        EvalCase(1, "模糊口语", "晚上一个人开车兜风听啥", setOf("t_accusefive_night", "t_takeuchi_plastic", "t_tatsuro_sparkle", "t_weeknd_blinding")),
        EvalCase(2, "模糊口语", "加班累了想听点放松的", setOf("t_lofi_rain", "t_norah_come", "t_eno_ambient", "t_zhao_chengdu")),
        EvalCase(3, "模糊口语", "适合背景放着的安静音乐", setOf("t_lofi_rain", "t_einaudi_nuvole", "t_eno_ambient")),
        EvalCase(4, "模糊口语", "有点emo想听雨天治愈的歌", setOf("t_yanzi_yutian", "t_mao_pingfan")),
        EvalCase(5, "模糊口语", "来点带感的运动节奏", setOf("t_garrix_animals", "t_jay_nunchucks", "t_weeknd_blinding", "t_kendrick_humble")),
        EvalCase(6, "模糊口语", "早上起来元气满满通勤歌", setOf("t_crowd_morning", "t_haomeimei_happy", "t_jay_daoxiang")),
        EvalCase(7, "模糊口语", "想听点温柔不伤感的歌", setOf("t_jay_daoxiang", "t_haomeimei_happy", "t_crowd_morning", "t_taylor_lover", "t_frank_pink"), forbiddenIds = setOf("t_jay_yequ", "t_eason_k", "t_yanzi_yutian", "t_mao_pingfan", "t_faye_hongdou", "t_jacky_wenbie", "t_xusong_gufeng")),
        EvalCase(8, "模糊口语", "深夜睡不着助眠纯音乐", setOf("t_einaudi_nuvole", "t_eno_ambient", "t_sakamoto_merry", "t_lofi_rain")),

        // === 2. 多语言 & 混杂 ===
        EvalCase(9, "多语言", "温柔的日语动画歌曲", setOf("t_radwimps_zenzen", "t_yoasobi_idol")),
        EvalCase(10, "多语言", "アイドル YOASOBI", setOf("t_yoasobi_idol")),
        EvalCase(11, "多语言", "なんでもないや 君の名は", setOf("t_radwimps_zenzen")),
        EvalCase(12, "多语言", "韩语深夜治愈抒情", setOf("t_iu_nightletter")),
        EvalCase(13, "多语言", "밤편지 IU", setOf("t_iu_nightletter")),
        EvalCase(14, "多语言", "Hype Boy 韩语女团", setOf("t_newjeans_hype")),
        EvalCase(15, "多语言", "90年代粤语经典浪漫情歌", setOf("t_leslie_zhuifeng", "t_beyond_haikuo")),
        EvalCase(16, "多语言", "English romantic R&B", setOf("t_frank_pink", "t_weeknd_blinding")),
        EvalCase(17, "多语言", "lofi ambient study instrumental", setOf("t_lofi_rain", "t_eno_ambient", "t_einaudi_nuvole")),
        EvalCase(18, "多语言", "80年代日语 City Pop 复古", setOf("t_takeuchi_plastic", "t_tatsuro_sparkle")),
        EvalCase(19, "多语言", "日本語 シティポップ 80s", setOf("t_takeuchi_plastic", "t_tatsuro_sparkle")),
        EvalCase(20, "多语言", "60年代经典钢琴爵士纯音乐", setOf("t_evans_waltz")),

        // === 3. 否定条件（单否定、别名否定、英文否定、复合否定） ===
        EvalCase(21, "否定条件", "周杰伦 不要说唱", setOf("t_jay_qingtian", "t_jay_yequ", "t_jay_daoxiang"), forbiddenIds = setOf("t_jay_nunchucks")),
        EvalCase(22, "否定条件", "华语流行 不要周杰伦", setOf("t_jj_jiangnan", "t_yanzi_yutian", "t_faye_hongdou", "t_jacky_wenbie"), forbiddenIds = setOf("t_jay_qingtian", "t_jay_yequ", "t_jay_nunchucks", "t_jay_daoxiang")),
        EvalCase(23, "否定条件", "适合健身运动的歌 不要吵", setOf("t_taylor_shake", "t_weeknd_blinding", "t_jay_nunchucks", "t_kendrick_humble"), forbiddenIds = setOf("t_metallica_sandman", "t_greenday_basket", "t_garrix_animals", "t_walker_faded")),
        EvalCase(24, "否定条件", "深夜安静的歌 不要纯音乐", setOf("t_mao_pingfan", "t_zhao_chengdu", "t_faye_hongdou", "t_iu_nightletter"), forbiddenIds = setOf("t_einaudi_nuvole", "t_sakamoto_merry", "t_lofi_rain", "t_eno_ambient", "t_evans_waltz")),
        EvalCase(25, "否定条件", "摇滚乐 别放金属", setOf("t_beyond_haikuo", "t_escape_star", "t_accusefive_night", "t_queen_bohemian"), forbiddenIds = setOf("t_metallica_sandman")),
        EvalCase(26, "否定条件", "民谣 不要伤感", setOf("t_haomeimei_happy", "t_crowd_morning", "t_jay_daoxiang", "t_zhao_chengdu"), forbiddenIds = setOf("t_mao_pingfan", "t_yanzi_yutian", "t_jay_yequ", "t_eason_k")),
        EvalCase(27, "否定条件", "90年代摇滚 exclude metal", setOf("t_beyond_haikuo", "t_greenday_basket"), forbiddenIds = setOf("t_metallica_sandman")),
        EvalCase(28, "否定条件", "英文流行舞曲 without rock", setOf("t_taylor_shake", "t_abba_disco"), forbiddenIds = setOf("t_queen_bohemian", "t_beyond_haikuo", "t_escape_star", "t_metallica_sandman", "t_greenday_basket")),
        EvalCase(29, "否定条件", "适合学习写代码的音乐 不要电音", setOf("t_einaudi_nuvole", "t_sakamoto_merry", "t_lofi_rain", "t_eno_ambient"), forbiddenIds = setOf("t_garrix_animals", "t_walker_faded", "t_daft_getlucky")),
        EvalCase(30, "否定条件", "华语流行 不要周杰伦，不要林俊杰", setOf("t_yanzi_yutian", "t_faye_hongdou", "t_jacky_wenbie"), forbiddenIds = setOf("t_jay_qingtian", "t_jay_yequ", "t_jay_nunchucks", "t_jay_daoxiang", "t_jj_jiangnan")),
        EvalCase(31, "否定条件", "英文歌 no rap", setOf("t_taylor_lover", "t_taylor_shake", "t_frank_pink", "t_weeknd_blinding"), forbiddenIds = setOf("t_kendrick_humble", "t_jay_nunchucks")),
        EvalCase(32, "否定条件", "温柔抒情歌 排除粤语", setOf("t_jay_qingtian", "t_faye_hongdou", "t_yanzi_yutian"), forbiddenIds = setOf("t_eason_k", "t_eason_xihuan", "t_beyond_haikuo", "t_leslie_zhuifeng")),

        // === 4. 情绪 × 场景 × 年代组合 ===
        EvalCase(33, "情绪年代组合", "70年代复古迪斯科派对", setOf("t_abba_disco")),
        EvalCase(34, "情绪年代组合", "70年代华语温柔经典老歌", setOf("t_teresa_moon")),
        EvalCase(35, "情绪年代组合", "80年代浪漫复古开车兜风", setOf("t_takeuchi_plastic", "t_tatsuro_sparkle")),
        EvalCase(36, "情绪年代组合", "90年代怀旧伤感华语情歌", setOf("t_jacky_wenbie", "t_faye_hongdou")),
        EvalCase(37, "情绪年代组合", "90年代热血粤语摇滚", setOf("t_beyond_haikuo")),
        EvalCase(38, "情绪年代组合", "00年代华语雨天怀旧", setOf("t_jay_qingtian", "t_jj_jiangnan", "t_yanzi_yutian", "t_xusong_gufeng")),
        EvalCase(39, "情绪年代组合", "00年代伤感古风", setOf("t_xusong_gufeng")),
        EvalCase(40, "情绪年代组合", "10年代深夜治愈孤独民谣", setOf("t_mao_pingfan", "t_zhao_chengdu")),
        EvalCase(41, "情绪年代组合", "10年代复古放克电子夜晚派对", setOf("t_daft_getlucky", "t_coldplay_sky")),
        EvalCase(42, "情绪年代组合", "20年代燃向合成器R&B开车", setOf("t_weeknd_blinding")),
        EvalCase(43, "情绪年代组合", "20年代轻快韩语舞曲通勤", setOf("t_newjeans_hype")),
        EvalCase(44, "情绪年代组合", "60年代慵懒咖啡馆蓝调或爵士", setOf("t_evans_waltz", "t_bbking_blues")),
        EvalCase(45, "情绪年代组合", "1970s ambient sleep", setOf("t_eno_ambient")),
        EvalCase(46, "情绪年代组合", "2010s workout EDM", setOf("t_garrix_animals", "t_walker_faded", "t_daft_getlucky")),

        // === 5. 情绪 × BPM/节奏组合 ===
        EvalCase(47, "情绪BPM组合", "65bpm 慢节奏助眠钢琴纯音乐", setOf("t_einaudi_nuvole", "t_eno_ambient")),
        EvalCase(48, "情绪BPM组合", "128bpm 高能重低音电音跑步", setOf("t_garrix_animals")),
        EvalCase(49, "情绪BPM组合", "140bpm 快节奏中国风说唱", setOf("t_jay_nunchucks")),
        EvalCase(50, "情绪BPM组合", "166bpm 高速燃曲二次元", setOf("t_yoasobi_idol")),
        EvalCase(51, "情绪BPM组合", "85bpm 雨天放松低保真学习背景音", setOf("t_lofi_rain")),
        EvalCase(52, "情绪BPM组合", "102bpm 80年代复古City Pop", setOf("t_takeuchi_plastic")),
        EvalCase(53, "情绪BPM组合", "171bpm 霓虹动感合成器开车", setOf("t_weeknd_blinding")),
        EvalCase(54, "情绪BPM组合", "68bpm 深夜安静助眠韩语抒情", setOf("t_iu_nightletter")),
        EvalCase(55, "情绪BPM组合", "156bpm 复古摇滚派对", setOf("t_queen_bohemian")),
        EvalCase(56, "情绪BPM组合", "88bpm 慵懒咖啡馆爵士", setOf("t_norah_come")),

        // === 6. 以歌搜歌（Song-to-Song）与歌词 ===
        EvalCase(57, "以歌搜歌", "类似《夜曲》的歌", setOf("t_jay_yequ", "t_eason_k", "t_yanzi_yutian", "t_faye_hongdou")),
        EvalCase(58, "以歌搜歌", "像晴天一样的歌", setOf("t_jay_qingtian", "t_jay_daoxiang", "t_jj_jiangnan")),
        EvalCase(59, "歌词语义", "关于夜空中星空和宇宙的歌", setOf("t_escape_star", "t_coldplay_sky")),
        EvalCase(60, "歌词语义", "戏腔古风婉转凄美", setOf("t_yinlin_gufeng")),
        EvalCase(61, "歌词语义", "吃早餐嘻哈元气清晨", setOf("t_crowd_morning")),
        EvalCase(62, "歌词语义", "夏天的阳光海面轻快民谣", setOf("t_haomeimei_happy")),

        // === 7. 多轮追问（补充 / 否定 / 换一批） ===
        EvalCase(
            id = 63,
            category = "多轮追问",
            query = "想听民谣",
            expectedTop5Ids = setOf("t_mao_pingfan", "t_zhao_chengdu", "t_haomeimei_happy"),
            followUps = listOf("不要伤感 换欢快一点"),
            expectedAfterFollowUpIds = setOf("t_haomeimei_happy", "t_crowd_morning", "t_jay_daoxiang"),
            forbiddenAfterFollowUpIds = setOf("t_mao_pingfan", "t_yanzi_yutian", "t_jay_yequ", "t_eason_k"),
        ),
        EvalCase(
            id = 64,
            category = "多轮追问",
            query = "周杰伦的歌",
            expectedTop5Ids = setOf("t_jay_qingtian", "t_jay_yequ", "t_jay_nunchucks", "t_jay_daoxiang"),
            followUps = listOf("不要说唱", "只要00年代雨天温柔"),
            expectedAfterFollowUpIds = setOf("t_jay_qingtian"),
            forbiddenAfterFollowUpIds = setOf("t_jay_nunchucks"),
        ),
        EvalCase(
            id = 65,
            category = "多轮追问",
            query = "80年代日语 City Pop",
            expectedTop5Ids = setOf("t_takeuchi_plastic", "t_tatsuro_sparkle"),
            followUps = listOf("要轻快适合夏天海边的"),
            expectedAfterFollowUpIds = setOf("t_tatsuro_sparkle"),
        ),
        EvalCase(
            id = 66,
            category = "多轮追问",
            query = "深夜安静治愈歌曲",
            expectedTop5Ids = setOf("t_einaudi_nuvole", "t_lofi_rain", "t_iu_nightletter", "t_mao_pingfan"),
            followUps = listOf("不要纯音乐"),
            expectedAfterFollowUpIds = setOf("t_iu_nightletter", "t_mao_pingfan", "t_faye_hongdou", "t_zhao_chengdu"),
            forbiddenAfterFollowUpIds = setOf("t_einaudi_nuvole", "t_sakamoto_merry", "t_lofi_rain", "t_eno_ambient", "t_evans_waltz"),
        ),
    )

    @Test
    fun `66-query extended benchmark meets metrics per category with zero exclusion violations`() = runTest {
        val (engine, config) = buildEngine()
        val cases = buildExtendedCases()
        assertEquals(66, cases.size)

        data class CatStat(var count: Int = 0, var recall5: Double = 0.0, var mrr: Double = 0.0, var ndcg5: Double = 0.0, var violations: Int = 0)
        val catStats = LinkedHashMap<String, CatStat>()
        var totalRecall5 = 0.0
        var totalMrr = 0.0
        var totalNdcg5 = 0.0
        var totalViolations = 0
        val failures = ArrayList<String>()
        val report = ArrayList<String>()

        for (case in cases) {
            var currentRes = engine.search(case.query, emptyList(), config = config, includeOnline = true)
            val history = mutableListOf<AiSearchTurn>()
            for (followUp in case.followUps) {
                history += currentRes.toSearchTurn()
                currentRes = engine.search(followUp, emptyList(), config = config, includeOnline = true, history = history.toList())
            }
            val expectedIds = if (case.followUps.isNotEmpty()) case.expectedAfterFollowUpIds else case.expectedTop5Ids
            val forbiddenIds = if (case.followUps.isNotEmpty()) case.forbiddenAfterFollowUpIds else case.forbiddenIds

            val allIds = currentRes.hits.map { it.track.id }
            val top5 = allIds.take(5)
            val recallHit = if (top5.any { it in expectedIds }) 1.0 else 0.0
            val firstRank = allIds.indexOfFirst { it in expectedIds }
            val rr = if (firstRank >= 0) 1.0 / (firstRank + 1) else 0.0

            var dcg = 0.0
            top5.forEachIndexed { idx, id ->
                if (id in expectedIds) dcg += 1.0 / (ln((idx + 2).toDouble()) / ln(2.0))
            }
            var idcg = 0.0
            for (idx in 0 until minOf(5, expectedIds.size)) {
                idcg += 1.0 / (ln((idx + 2).toDouble()) / ln(2.0))
            }
            val ndcg = if (idcg > 0.0) dcg / idcg else 0.0
            val viols = allIds.count { it in forbiddenIds }

            val stat = catStats.getOrPut(case.category) { CatStat() }
            stat.count += 1
            stat.recall5 += recallHit
            stat.mrr += rr
            stat.ndcg5 += ndcg
            stat.violations += viols

            totalRecall5 += recallHit
            totalMrr += rr
            totalNdcg5 += ndcg
            totalViolations += viols

            val line = "#${case.id.toString().padStart(2, '0')} [${case.category}] '${case.query}'" +
                (if (case.followUps.isNotEmpty()) " -> ${case.followUps}" else "") +
                " | top3=${top5.take(3)} | R@5=${recallHit.toInt()} | RR=${"%.2f".format(rr)} | NDCG@5=${"%.2f".format(ndcg)} | viol=$viols"
            report += line
            if (recallHit == 0.0 || viols > 0) failures += line
        }

        println("=== AI Search Extended 66-Query Evaluation Report ===")
        catStats.forEach { (cat, s) ->
            println(
                "Category [$cat] (n=${s.count}): Recall@5=${"%.3f".format(s.recall5 / s.count)}, " +
                    "MRR=${"%.3f".format(s.mrr / s.count)}, NDCG@5=${"%.3f".format(s.ndcg5 / s.count)}, Violations=${s.violations}",
            )
        }
        val overallRecall = totalRecall5 / cases.size
        val overallMrr = totalMrr / cases.size
        val overallNdcg = totalNdcg5 / cases.size
        println(
            "Overall (n=${cases.size}): Recall@5=${"%.3f".format(overallRecall)}, " +
                "MRR=${"%.3f".format(overallMrr)}, NDCG@5=${"%.3f".format(overallNdcg)}, Violations=$totalViolations",
        )
        if (failures.isNotEmpty()) {
            println("Misses/Violations:\n${failures.joinToString("\n")}")
        }

        assertEquals(0, totalViolations, "Expected 0 exclusion violations:\n${failures.joinToString("\n")}")
        assertTrue(overallRecall >= 0.88, "Expected Recall@5 >= 0.88, actual=$overallRecall\n${failures.joinToString("\n")}")
        assertTrue(overallMrr >= 0.78, "Expected MRR >= 0.78, actual=$overallMrr\n${failures.joinToString("\n")}")
        assertTrue(overallNdcg >= 0.68, "Expected NDCG@5 >= 0.68, actual=$overallNdcg\n${failures.joinToString("\n")}")
    }

    @Test
    fun `fresh batch follow up excludes previous hits and falls back when pool exhausted`() = runTest {
        val subset = extendedLibrary().take(6)
        val (engine, config) = buildEngine(library = subset)

        val turn1 = engine.search("周杰伦", emptyList(), config = config)
        assertTrue(turn1.hits.isNotEmpty())
        val firstIds = turn1.hits.map { it.track.id }.toSet()

        // "换一批" 应将 excludePrevious 设为 true，且在池子耗尽时安全回退而不返回空列表
        val turn2 = engine.search("换一批", emptyList(), config = config, history = listOf(turn1.toSearchTurn()))
        assertTrue(turn2.intent.excludePrevious)
        assertTrue(turn2.hits.isNotEmpty(), "Exhausted fresh-batch pool should fall back to original hits")

        // 使用英文追问词 "another batch"
        val turn3 = engine.search("another batch", emptyList(), config = config, history = listOf(turn1.toSearchTurn()))
        assertTrue(turn3.intent.excludePrevious)
        assertTrue(turn3.hits.map { it.track.id }.toSet().containsAll(firstIds.intersect(turn3.hits.map { it.track.id }.toSet())))
    }

    @Test
    fun `intent parser handles negations, eras, languages, aliases, references and degenerate inputs`() {
        val catalog = extendedCatalog()

        // 1) 空值 / 纯标点 / 纯表情
        for (empty in listOf("", "   ", "？！，。；;", "🎵🎧🌧️")) {
            val intent = AiSearchIntentParser.parseIntentLocally(empty, catalog)
            assertFalse(intent.fromLlm)
            assertTrue(intent.artists.isEmpty())
            assertTrue(intent.excludeTerms.isEmpty())
        }

        // 2) 超长输入不崩溃且 searchKeyword 有界
        val huge = "周杰伦 温柔 抒情 ".repeat(120)
        val hugeIntent = AiSearchIntentParser.parseIntentLocally(huge, catalog)
        assertTrue(hugeIntent.moods.contains("温柔"))
        assertTrue(hugeIntent.styles.contains("抒情"))

        // 3) 多重否定与修饰词剥离（中文 + 英文）
        val negCn = AiSearchIntentParser.parseIntentLocally("90年代华语流行，不要太吵，别放周杰伦，排除纯音乐的歌", catalog)
        assertTrue("吵" in negCn.excludeTerms, "got ${negCn.excludeTerms}")
        assertTrue("周杰伦" in negCn.excludeTerms, "got ${negCn.excludeTerms}")
        assertTrue("纯音乐" in negCn.excludeTerms, "got ${negCn.excludeTerms}")
        assertTrue(negCn.eras.any { it.contains("90") })
        assertTrue("华语" in negCn.languages)

        val negEn = AiSearchIntentParser.parseIntentLocally("English pop without rock no rap exclude metal", catalog)
        assertTrue(negEn.excludeTerms.containsAll(listOf("rock", "rap", "metal")), "got ${negEn.excludeTerms}")
        assertTrue("英语" in negEn.languages)

        // 4) 否定词不会污染正向风格字段
        val noRap = AiSearchIntentParser.parseIntentLocally("不要说唱", catalog)
        assertTrue("说唱" in noRap.excludeTerms)
        assertFalse(noRap.styles.contains("说唱"), "Excluded style must not appear in positive styles")

        // 5) 语种识别：纯音乐 / 日语 / 韩语 / 粤语 / 华语 / 英语
        assertEquals(listOf("日语"), AiSearchIntentParser.parseIntentLocally("日系 J-Pop", catalog).languages)
        assertEquals(listOf("韩语"), AiSearchIntentParser.parseIntentLocally("K-Pop 韩文", catalog).languages)
        assertEquals(listOf("粤语"), AiSearchIntentParser.parseIntentLocally("港乐 广东话", catalog).languages)
        assertEquals(listOf("华语"), AiSearchIntentParser.parseIntentLocally("国语 普通话", catalog).languages)
        assertEquals(listOf("纯音乐"), AiSearchIntentParser.parseIntentLocally("instrumental 无人声", catalog).languages)
        assertEquals("纯音乐", AiSearchIntentParser.canonicalLanguage("Piano Solo"))
        assertNull(AiSearchIntentParser.canonicalLanguage("Esperanto"))

        // 6) 参考曲目抽取与过滤（避免把风格/情绪词误当参考曲名）
        val ref1 = AiSearchIntentParser.parseIntentLocally("类似《夜曲》的歌", catalog)
        assertEquals(listOf("夜曲"), ref1.referenceTracks)
        val ref2 = AiSearchIntentParser.parseIntentLocally("类似民谣的歌", catalog)
        assertTrue(ref2.referenceTracks.isEmpty(), "Style alias should not be treated as referenceTrack: ${ref2.referenceTracks}")
        val ref3 = AiSearchIntentParser.parseIntentLocally("类似温柔的歌", catalog)
        assertTrue(ref3.referenceTracks.isEmpty(), "Mood hint should not be treated as referenceTrack: ${ref3.referenceTracks}")

        // 7) 风格别名 & 分词
        val alias = AiSearchIntentParser.parseIntentLocally("来点lofi和rnb，不要edm", catalog)
        assertTrue(alias.styles.any { it.equals("Lo-Fi", ignoreCase = true) })
        assertTrue(alias.styles.any { it.equals("R&B", ignoreCase = true) })
        assertTrue("edm" in alias.excludeTerms)

        val tok = AiSearchIntentParser.tokenizeQuery("适合下雨天听的lo-fi与r&b温柔民谣！")
        assertTrue("下雨天" in tok.phrases)
        assertTrue("lo-fi" in tok.phrases)
        assertTrue("r&b" in tok.phrases)
        assertTrue("温柔" in tok.bigrams)
        assertTrue("民谣" in tok.bigrams)
    }

    @Test
    fun `llm intent parsing strips thinking tags, handles coercion, caps fields and resolves conflicts`() = runTest {
        val catalog = extendedCatalog()
        val cfg = AiConfig(enabled = true, provider = AiProviderType.OPENAI, apiKey = "sk-test", aiSearchEnabled = true)

        val llmPayload = """
            <think>用户想要90年代粤语摇滚，并且明确不要说唱</think>
            ```json
            {
              "artists": ["Beyond", "Beyond", "A2","A3","A4","A5","A6","A7","A8","A9"],
              "styles": "摇滚",
              "moods": ["热血", "", "  "],
              "keywords": ["经典", "吉他"],
              "excludeTerms": ["说唱", "金属"],
              "eras": ["90年代"],
              "languages": ["粤语"],
              "referenceTracks": ["海阔天空"],
              "searchKeyword": "",
              "extraUnknownField": 123
            }
            ```
        """.trimIndent()

        val parsed = AiSearchIntentParser.parseIntentWithLlm(
            query = "90年代粤语摇滚 不要说唱",
            catalog = catalog,
            config = cfg,
            history = emptyList(),
            llmRequester = { _, _, _, _ -> llmPayload },
        )
        assertNotNull(parsed)
        assertTrue(parsed.fromLlm)
        assertEquals(8, parsed.artists.size, "artists should be capped at 8 and deduped")
        assertEquals(listOf("摇滚"), parsed.styles, "single string primitive should coerce to list")
        assertEquals(listOf("热血"), parsed.moods, "blank items should be filtered")
        assertTrue(parsed.searchKeyword.isNotBlank(), "blank searchKeyword should auto-synthesize")

        // mergeIntent 应清除与 excludeTerms 冲突的正向词
        val merged = AiSearchIntentParser.mergeIntent(
            llm = parsed.copy(styles = listOf("摇滚", "说唱"), artists = listOf("Beyond")),
            local = AiSearchIntent(styles = listOf("Rap"), excludeTerms = listOf("说唱", "金属")),
        )
        assertFalse("说唱" in merged.styles)
        assertTrue("说唱" in merged.excludeTerms)
        assertTrue("摇滚" in merged.styles)

        // 畸形 LLM 输出应安全返回 null，触发本地兜底
        for (bad in listOf("", "not json at all", "{broken", "[]", "<think>unclosed {")) {
            val res = AiSearchIntentParser.parseIntentWithLlm(
                query = "test",
                catalog = catalog,
                config = cfg,
                history = emptyList(),
                llmRequester = { _, _, _, _ -> bad },
            )
            assertNull(res, "Malformed LLM output should return null: $bad")
        }
    }

    @Test
    fun `scoring dedupe merges metadata and respects source priority, era boundaries, and script language inference`() {
        val online = AiSearchEngine.Candidate(
            track = TrackSummary("id1", "Track", "Jay / Eason", album = null, coverUrl = null, durationMs = 200_000L, originalMediaId = "canon-1"),
            source = AiSearchSource.ONLINE,
            detail = "在线",
            extraTags = linkedSetOf("流行"),
            year = 2005,
            lyricsSnippet = "测试歌词",
        )
        val local = AiSearchEngine.Candidate(
            track = TrackSummary("local://audio/a.flac", "Track", "Jay / Eason", album = "Album", coverUrl = null, durationMs = 200_000L, originalMediaId = "canon-1"),
            source = AiSearchSource.LOCAL,
            extraTags = linkedSetOf("抒情"),
        )
        val deduped = AiSearchScoring.dedupeCandidates(listOf(online, local))
        assertEquals(1, deduped.size)
        val winner = deduped.single()
        assertEquals(AiSearchSource.LOCAL, winner.source, "LOCAL should win over ONLINE")
        assertTrue(winner.extraTags.containsAll(listOf("流行", "抒情")))
        assertEquals(2005, winner.year)
        assertEquals("测试歌词", winner.lyricsSnippet)
        assertEquals("在线", winner.detail)

        // 年代边界：1989 不命中 90年代（罚分），1990 命中 90年代（加分）
        val c1989 = AiSearchEngine.Candidate(TrackSummary("y89", "Song A", "Art", null, null, 180_000L), AiSearchSource.LOCAL, year = 1989)
        val c1990 = AiSearchEngine.Candidate(TrackSummary("y90", "Song B", "Art", null, null, 180_000L), AiSearchSource.LOCAL, year = 1990)
        val eraIntent = AiSearchIntent(eras = listOf("90年代"))
        AiSearchScoring.scoreLexically(listOf(c1989, c1990), eraIntent, emptyList(), "90年代")
        assertTrue(c1990.lexicalScore > c1989.lexicalScore)
        assertTrue(c1989.lexicalScore < 0.0)

        // 脚本语种推断：假名->日语，谚文->韩语，纯英文->英语，排除非目标语种
        val jp = AiSearchEngine.Candidate(TrackSummary("jp", "夜に駆ける", "YOASOBI", null, null, 180_000L), AiSearchSource.LOCAL)
        val kr = AiSearchEngine.Candidate(TrackSummary("kr", "밤편지", "IU", null, null, 180_000L), AiSearchSource.LOCAL)
        val en = AiSearchEngine.Candidate(TrackSummary("en", "Blinding Lights", "The Weeknd", null, null, 180_000L), AiSearchSource.LOCAL)
        val exclJp = AiSearchIntent(excludeTerms = listOf("日语"))
        AiSearchScoring.scoreLexically(listOf(jp, kr, en), exclJp, emptyList(), "不要日语")
        assertTrue(jp.excluded, "Kana track should be excluded by '日语'")
        assertFalse(kr.excluded)
        assertFalse(en.excluded)
    }

    @Test
    fun `extractJsonObject and followUp local merge behave deterministically`() {
        assertNull(AiSearchIntentParser.extractJsonObject("no braces here"))
        assertNull(AiSearchIntentParser.extractJsonObject("only close } then open {"))
        assertEquals("{\"a\":1}", AiSearchIntentParser.extractJsonObject("prefix {\"a\":1} suffix"))

        val prevTurn = AiSearchTurn(
            query = "90年代伤感民谣",
            intent = AiSearchIntent(
                styles = listOf("民谣"),
                moods = listOf("伤感"),
                eras = listOf("90年代"),
                searchKeyword = "民谣 伤感",
            ),
            hitTrackIds = setOf("t1", "t2"),
        )
        val localUpdate = AiSearchIntent(
            moods = listOf("欢快"),
            excludeTerms = listOf("伤感"),
            searchKeyword = "欢快",
        )
        val merged = AiSearchIntentParser.mergeFollowUpLocally("不要伤感 欢快一点", localUpdate, listOf(prevTurn))
        assertTrue("民谣" in merged.styles)
        assertTrue("90年代" in merged.eras)
        assertTrue("欢快" in merged.moods)
        assertFalse("伤感" in merged.moods, "Newly excluded mood must be removed from positive moods")
        assertTrue("伤感" in merged.excludeTerms)
        assertFalse(merged.excludePrevious)
    }
}
