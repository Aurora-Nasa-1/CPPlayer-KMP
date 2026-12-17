"""生成 `core/src/commonMain/kotlin/cp/player/core/lyrics/EnglishLexiconTable.kt`。

数据源：
- CMU Pronouncing Dictionary (`cmusphinx/cmudict`, BSD-2-Clause)
- Google 10000 English (`first20hours/google-10000-english`, MIT)

用法：
    python scripts/gen_english_lexicon.py
    python scripts/gen_english_lexicon.py --cmudict path/to/cmudict.dict --freq path/to/freq.txt --limit 6500
"""

import argparse
import os
import re
import sys
import urllib.request

CMUDICT_URL = "https://raw.githubusercontent.com/cmusphinx/cmudict/master/cmudict.dict"
FREQ_URL = "https://raw.githubusercontent.com/first20hours/google-10000-english/master/google-10000-english.txt"

ALPHABET = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz-_"
assert len(ALPHABET) == 64

# 必须收录的高频歌词词与常见缩略词（过滤非字母后的小写形式）
MUST_INCLUDE = [
    "love", "heart", "night", "light", "time", "life", "dream", "eyes",
    "soul", "hold", "feel", "stay", "day", "way", "say", "fly",
    "cry", "sky", "home", "hope", "pain", "rain", "tears", "lost",
    "fall", "call", "shine", "free", "world", "mind", "find", "burn",
    "dark", "deep", "keep", "breathe", "fire", "desire",
    "baby", "never", "forever", "together", "always", "remember", "beautiful", "somebody",
    "everybody", "without", "waiting", "falling", "calling", "broken", "lonely", "shadow",
    "memories", "believing", "reason", "season", "silence", "promise", "heaven", "angel",
    "yeah", "yea", "oh", "ooh", "ah", "ahh", "whoa", "woah", "hey", "la", "na", "uh",
    "the", "a", "an", "to", "in", "of", "at", "by", "for", "on", "with", "and",
    "but", "or", "is", "am", "are", "was", "were", "it", "its", "that", "this", "my",
    "your", "me", "you", "we", "they", "so", "just", "now",
    # 常见歌词缩略词 / 口语词
    "im", "youre", "were", "theyre", "hes", "shes", "its", "thats", "whats", "whos",
    "dont", "cant", "wont", "didnt", "doesnt", "isnt", "arent", "wasnt", "werent",
    "havent", "hasnt", "hadnt", "wouldnt", "couldnt", "shouldnt", "aint",
    "ill", "youll", "hell", "shell", "well", "theyll", "ive", "youve", "weve", "theyve",
    "id", "youd", "hed", "shed", "wed", "theyd", "gonna", "wanna", "gotta", "kinda",
    "sorta", "outta", "cause", "bout", "em", "til", "till", "ya", "yo",
    "melody", "rhythm", "whisper", "echo", "starlight", "sunshine", "moonlight", "midnight",
    "goodbye", "tonight", "tomorrow", "yesterday", "paradise", "symphony", "harmony",
    "emotion", "devotion", "destiny", "eternity", "infinity", "butterfly", "heartbeat",
    "teardrop", "teardrops", "firelight", "highway", "runaway", "faraway", "everywhere",
    "nowhere", "somewhere", "anything", "everything", "nothing", "someone", "anyone",
    "everyone", "alone", "apart", "alive", "awake", "asleep", "afraid", "around",
    "inside", "outside", "beside", "behind", "beyond", "between", "beneath", "above",
    "across", "against", "almost", "already", "also", "although", "among", "another",
]

# CMUdict ARPABET 尾音收势分类：
# 0 = 元音收尾（0ms）
# 1 = 鼻音/流音 M/N/NG/L/R（15ms）
# 2 = 浊塞音/浊擦音/浊塞擦音（30ms）
# 3 = 清塞音/清擦音/清塞擦音（45ms）
NASAL_LIQUID = {"M", "N", "NG", "L", "R"}
VOICED_OBS = {"B", "D", "G", "V", "DH", "Z", "ZH", "JH"}
VOICELESS_OBS = {"P", "T", "K", "F", "TH", "S", "SH", "CH", "HH"}

# 缩略词在 CMUdict 可能写作带撇号形式，同时建立去撇号别名映射
CONTRACTION_ALIASES = {
    "im": "i'm", "youre": "you're", "theyre": "they're", "hes": "he's", "shes": "she's",
    "thats": "that's", "whats": "what's", "whos": "who's", "dont": "don't", "cant": "can't",
    "wont": "won't", "didnt": "didn't", "doesnt": "doesn't", "isnt": "isn't", "arent": "aren't",
    "wasnt": "wasn't", "werent": "weren't", "havent": "haven't", "hasnt": "hasn't", "hadnt": "hadn't",
    "wouldnt": "wouldn't", "couldnt": "couldn't", "shouldnt": "shouldn't", "aint": "ain't",
    "youll": "you'll", "theyll": "they'll", "ive": "i've", "youve": "you've",
    "weve": "we've", "theyve": "they've", "youd": "you'd", "theyd": "they'd",
    "bout": "'bout", "cause": "'cause", "em": "'em", "til": "'til",
}


def fetch_lines(url: str) -> list[str]:
    with urllib.request.urlopen(url, timeout=30) as resp:
        return resp.read().decode("utf-8", errors="replace").splitlines()


def load_lines(path: str | None, url: str) -> list[str]:
    if path and os.path.exists(path):
        with open(path, encoding="utf-8", errors="replace") as f:
            return f.read().splitlines()
    return fetch_lines(url)


def parse_cmudict(lines: list[str]) -> dict[str, tuple[int, list[int], int]]:
    """返回 word -> (syllable_count, stresses[0..5], coda_class)。"""
    entries: dict[str, tuple[int, list[int], int]] = {}
    variant_re = re.compile(r"\(\d+\)$")
    for raw in lines:
        line = raw.strip()
        if not line or line.startswith(";;;"):
            continue
        # cmudict.dict 可能带行尾注释 `# ...`
        if " # " in line:
            line = line.split(" # ", 1)[0].strip()
        parts = line.split()
        if len(parts) < 2:
            continue
        head = parts[0].lower()
        # 跳过带 (2)/(3) 的多音变体，优先保留主读音
        if variant_re.search(head):
            continue
        phonemes = parts[1:]
        stresses = []
        for ph in phonemes:
            if ph[-1] in "012":
                stresses.append(int(ph[-1]))
        if not stresses:
            continue
        last_ph = phonemes[-1]
        if last_ph[-1] in "012":
            coda = 0
        elif last_ph in NASAL_LIQUID:
            coda = 1
        elif last_ph in VOICED_OBS:
            coda = 2
        else:
            coda = 3
        syllables = min(max(len(stresses), 1), 7)
        # 确保单音节若标为 0（如虚词 "the" AH0）或 1，保留原值；最多记录前 6 个音节重读
        entries[head] = (syllables, stresses[:6], coda)
    return entries


def encode_entry(syllables: int, stresses: list[int], coda: int) -> str:
    """18 bit = 3 个 6-bit 字符:
    bits 0..2: syllables (1..7)
    bits 3..4: codaClass (0..3)
    bits 5..16: 6 个音节重读 (0/1/2), 每音节 2 bit
    """
    val = (syllables & 0b111) | ((coda & 0b11) << 3)
    for idx, s in enumerate(stresses[:6]):
        val |= (s & 0b11) << (5 + idx * 2)
    c0 = ALPHABET[(val >> 12) & 63]
    c1 = ALPHABET[(val >> 6) & 63]
    c2 = ALPHABET[val & 63]
    return c0 + c1 + c2


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--cmudict", default=None)
    ap.add_argument("--freq", default=None)
    ap.add_argument("--limit", type=int, default=6500)
    ap.add_argument("--out", default=None)
    args = ap.parse_args()

    print("Loading CMUdict and frequency list...")
    cmu_lines = load_lines(args.cmudict, CMUDICT_URL)
    freq_lines = load_lines(args.freq, FREQ_URL)
    cmu = parse_cmudict(cmu_lines)
    print(f"  CMUdict entries: {len(cmu)}")

    # 仅保留纯小写字母键（与 PhoneticPriors.clean 逻辑一致）
    selected: dict[str, tuple[int, list[int], int]] = {}

    def try_add(clean_word: str):
        if clean_word in selected:
            return True
        if not clean_word or not clean_word.isalpha() or not clean_word.isascii():
            return False
        if clean_word in cmu:
            selected[clean_word] = cmu[clean_word]
            return True
        alias = CONTRACTION_ALIASES.get(clean_word)
        if alias and alias in cmu:
            selected[clean_word] = cmu[alias]
            return True
        return False

    for w in MUST_INCLUDE:
        try_add(w.lower())

    for raw in freq_lines:
        if len(selected) >= args.limit:
            break
        w = raw.strip().lower()
        if len(w) == 1 and w not in ("a", "i", "o"):
            continue
        try_add(w)

    # 排序以便二分查找或有序构建
    items = sorted(selected.items(), key=lambda kv: kv[0])
    words_joined = "|".join(k for k, _ in items)
    packed_joined = "".join(encode_entry(syl, st, coda) for _, (syl, st, coda) in items)

    def chunk_str(s: str, width: int = 120) -> str:
        return "\n".join(
            '            "%s",' % s[i:i + width]
            for i in range(0, len(s), width)
        )

    def split_chunks(s: str, max_len: int = 12000) -> list[str]:
        return [s[i:i + max_len] for i in range(0, len(s), max_len)]

    # 为避免单条字符串常量接近 JVM 64KB 限制，按 ~12KB 分块
    word_parts = []
    cur = []
    cur_len = 0
    for k, _ in items:
        add_len = len(k) + (1 if cur else 0)
        if cur_len + add_len > 12000:
            word_parts.append("|".join(cur))
            cur = [k]
            cur_len = len(k)
        else:
            cur.append(k)
            cur_len += add_len
    if cur:
        word_parts.append("|".join(cur))

    word_chunks_kt = "\n".join(
        f'        buildString {{\n{chunk_str(part)}\n        }},'.replace(
            '            "', '            append("'
        ).replace('",', '")')
        for part in word_parts
    )
    packed_parts = split_chunks(packed_joined, 12000)
    packed_chunks_kt = "\n".join(
        f'        buildString {{\n{chunk_str(part)}\n        }},'.replace(
            '            "', '            append("'
        ).replace('",', '")')
        for part in packed_parts
    )

    # 更简洁：直接生成 String 数组字面量，每行最多 120 字符
    def format_string_array(parts: list[str]) -> str:
        out_lines = []
        for idx, part in enumerate(parts):
            lines = [part[i:i + 110] for i in range(0, len(part), 110)]
            expr = " +\n            ".join(f'"{ln}"' for ln in lines)
            comma = "," if idx < len(parts) - 1 else ""
            out_lines.append(f"        {expr}{comma}")
        return "\n".join(out_lines)

    out_path = args.out or os.path.join(
        os.path.dirname(os.path.dirname(os.path.abspath(__file__))),
        "core/src/commonMain/kotlin/cp/player/core/lyrics/EnglishLexiconTable.kt",
    )

    body = f'''package cp.player.core.lyrics

/**
 * 常用英文歌词与高频词的「音节数 · 音节重读位置 · 词尾辅音收势」速查表。
 *
 * ## 为什么需要它
 * 1. 仅靠手写 130 个词会导致未命中词默认「首音节 1.0、其余 0.72」——像 `forever`、`together`、
 *    `remember`、`without` 等次重读在第二音节的词全部分错；
 * 2. 仅靠拼写末字母判断收势会把 `love`、`breathe` 误判为开音节（末字母 `e` 不发音）。
 *
 * ## 编码
 * [PACKED] 每 3 个 Base64 字符（18 bit）对应一个词条：
 * - `bits 0..2`：音节数 `1..7`
 * - `bits 3..4`：词尾收势类 `0=元音(0ms) · 1=鼻/流音(15ms) · 2=浊阻音(30ms) · 3=清阻音(45ms)`
 * - `bits 5..16`：前 6 个音节各自重读等级（每音节 2 bit：`0=非重读 · 1=主重读 · 2=次重读`）
 *
 * ## 数据来源
 * - CMU Pronouncing Dictionary (`cmusphinx/cmudict`, BSD-2-Clause)
 * - Google 10000 English (`first20hours/google-10000-english`, MIT)
 * 共收录 {len(items)} 词。**由 `scripts/gen_english_lexicon.py` 生成，勿手改。**
 */
internal object EnglishLexiconTable {{

    private const val ALPHABET = "{ALPHABET}"

    private val WORD_CHUNKS = arrayOf(
{format_string_array(word_parts)}
    )

    private val PACKED_CHUNKS = arrayOf(
{format_string_array(packed_parts)}
    )

    private val packedAll: String by lazy {{
        buildString({len(packed_joined)}) {{
            for (chunk in PACKED_CHUNKS) append(chunk)
        }}
    }}

    private val index: Map<String, Int> by lazy {{
        HashMap<String, Int>({len(items) * 4 // 3}).apply {{
            var i = 0
            for (chunk in WORD_CHUNKS) {{
                var start = 0
                while (start <= chunk.length) {{
                    val sep = chunk.indexOf('|', start)
                    val end = if (sep < 0) chunk.length else sep
                    if (end > start) {{
                        put(chunk.substring(start, end), i++)
                    }}
                    if (sep < 0) break
                    start = sep + 1
                }}
            }}
        }}
    }}

    fun contains(cleanWord: String): Boolean = index.containsKey(cleanWord)

    /** 音节数 `1..7`；未命中返回 null。 */
    fun syllableCount(cleanWord: String): Int? = rawOf(cleanWord)?.let {{ it and 0b111 }}

    /** 词尾收势类 `0..3`；未命中返回 null。 */
    fun codaClass(cleanWord: String): Int? = rawOf(cleanWord)?.let {{ (it shr 3) and 0b11 }}

    /** 前 6 个音节的重读等级数组（`0=非重读, 1=主重读, 2=次重读`）；未命中返回 null。 */
    fun stressPattern(cleanWord: String): IntArray? {{
        val raw = rawOf(cleanWord) ?: return null
        val n = raw and 0b111
        val capped = minOf(n, 6)
        return IntArray(capped) {{ idx -> (raw shr (5 + idx * 2)) and 0b11 }}
    }}

    private fun rawOf(cleanWord: String): Int? {{
        val i = index[cleanWord] ?: return null
        val p = packedAll
        val offset = i * 3
        if (offset + 2 >= p.length) return null
        val v0 = ALPHABET.indexOf(p[offset])
        val v1 = ALPHABET.indexOf(p[offset + 1])
        val v2 = ALPHABET.indexOf(p[offset + 2])
        if (v0 < 0 || v1 < 0 || v2 < 0) return null
        return (v0 shl 12) or (v1 shl 6) or v2
    }}
}}
'''
    with open(out_path, "w", encoding="utf-8", newline="\n") as f:
        f.write(body)
    print(f"Generated {out_path}")
    print(f"  Words: {len(items)}, packed chars: {len(packed_joined)}, file size: {os.path.getsize(out_path)} B")
    if len(items) < 4000:
        sys.exit("Too few words selected!")


if __name__ == "__main__":
    main()
