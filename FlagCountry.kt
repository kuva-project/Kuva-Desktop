package com.kuva.vpn.ui.common

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * patch 421: FULLY self-drawn country flags - no PNG resources, no emoji,
 * no dependency on the OS. Every country either renders its tricolor/cross/
 * roundel design here or falls back to a compact ISO code badge, so a row
 * flag is ALWAYS visible on Windows (073w lesson twice burned).
 * Also hosts the shared smart country lookup used by the config rows.
 */

@Composable
fun FlagOrBadge(
    iso: String?,
    modifier: Modifier = Modifier,
    width: Dp = 21.dp,
    height: Dp = 15.dp,
) {
    val norm = iso?.trim()?.uppercase()?.take(2).orEmpty()
    val valid = norm.length == 2 && norm.all { it in 'A'..'Z' }
    if (!valid) return
    val design = flagDesign[norm]
    if (design == null) {
        // no drawn design for this ISO: compact code badge (always renders)
        Box(
            modifier = modifier
                .size(width = width, height = height)
                .clip(RoundedCornerShape(3.dp))
                .background(Color(0xFF2E2E33)),
            contentAlignment = Alignment.Center,
        ) {
            Text(norm, fontSize = 8.sp, color = Color.White, fontWeight = FontWeight.SemiBold)
        }
        return
    }
    Canvas(
        modifier = modifier
            .size(width = width, height = height)
            .clip(RoundedCornerShape(3.dp))
    ) {
        val parts = design.split(';')
        val kind = parts[0]
        val palette = if (kind == "US") "" else parts.drop(1).joinToString(";")
        val w = size.width
        val h = size.height
        val cols = palette.split(';').map { parseHex(it) }
        fun rect(c: Color, x: Float, y: Float, rw: Float, rh: Float) =
            drawRect(c, topLeft = Offset(x, y), size = Size(rw, rh))
        when (kind) {
            "H", "V" -> { // horizontal / vertical stripes (2 or 3)
                val n = cols.size
                cols.forEachIndexed { i, c ->
                    if (kind == "H") rect(c, 0f, h * i / n, w, h / n + 0.6f)
                    else rect(c, w * i / n, 0f, w / n + 0.6f, h)
                }
            }
            "X", "X2" -> { // nordic cross; X2 = double (NO/IS)
                rect(cols[0], 0f, 0f, w, h)
                val bars = if (kind == "X") listOf(cols[1]) else listOf(cols[1], cols[2])
                val bws = if (kind == "X") listOf(h * 0.22f) else listOf(h * 0.36f, h * 0.18f)
                bars.forEachIndexed { bi, c ->
                    val bw = bws[bi]
                    rect(c, w * 0.375f - bw / 2, 0f, bw, h)
                    rect(c, 0f, h / 2 - bw / 2, w, bw)
                }
            }
            "P", "P2" -> { // centered plus (CH) / layered plus (GB approximation)
                rect(cols[0], 0f, 0f, w, h)
                val layers = if (kind == "P") listOf(cols[1]) else listOf(cols[1], cols[2])
                val ths = if (kind == "P") listOf(h * 0.22f) else listOf(h * 0.36f, h * 0.18f)
                layers.forEachIndexed { li, c ->
                    val t = ths[li]
                    val armW = w * (if (kind == "P") 0.62f else 1f)
                    rect(c, w / 2 - armW / 2, h / 2 - t / 2, armW, t)
                    rect(c, w / 2 - t / 2, 0f, t, h)
                }
            }
            "C" -> { // roundel (JP/TR/KR/VN/...)
                rect(cols[0], 0f, 0f, w, h)
                drawCircle(cols[1], radius = h * 0.32f, center = Offset(w / 2, h / 2))
            }
            "T" -> { // hoist triangle over stripes (CZ)
                cols.take(2).forEachIndexed { i, c -> rect(c, 0f, h * i / 2, w, h / 2 + 0.6f) }
                val p = Path().apply {
                    moveTo(0f, 0f); lineTo(w * 0.5f, h / 2); lineTo(0f, h); close()
                }
                drawPath(p, cols[2])
            }
            "US" -> { // simplified stars&stripes
                for (i in 0 until 13) {
                    rect(if (i % 2 == 0) Color(0xFFB22234) else Color.White,
                        0f, h * i / 13f, w, h / 13f + 0.6f)
                }
                rect(Color(0xFF3C3B6E), 0f, 0f, w * 0.42f, h * 7f / 13f)
            }
            "BR" -> { // green field, yellow rhombus, blue globe
                rect(cols[0], 0f, 0f, w, h)
                val p = Path().apply {
                    moveTo(w / 2, h * 0.08f); lineTo(w * 0.92f, h / 2)
                    lineTo(w / 2, h * 0.92f); lineTo(w * 0.08f, h / 2); close()
                }
                drawPath(p, cols[1])
                drawCircle(cols[2], radius = h * 0.22f, center = Offset(w / 2, h / 2))
            }
        }
    }
}

private fun parseHex(s: String): Color = runCatching {
    Color((0xFF000000L or s.removePrefix("#").toLong(16)).toInt())
}.getOrDefault(Color.Gray)

/** kind;palette strings - kept tiny so the table stays readable. */
private val flagDesign: Map<String, String> = mapOf(
    // horizontal stripes
    "DE" to "H;#000000;#DD0000;#FFCE00",
    "NL" to "H;#AE1C28;#FFFFFF;#21468B",
    "RU" to "H;#FFFFFF;#0039A6;#D52B1E",
    "AT" to "H;#ED2939;#FFFFFF;#ED2939",
    "HU" to "H;#CE2939;#FFFFFF;#477050",
    "BG" to "H;#FFFFFF;#00966E;#D62612",
    "EE" to "H;#0072CE;#000000;#FFFFFF",
    "LT" to "H;#FDB913;#006A44;#C1272D",
    "AM" to "H;#D90012;#0033A0;#F2A800",
    "AR" to "H;#74ACDF;#FFFFFF;#74ACDF",
    "UA" to "H;#005BBB;#FFD500",
    "PL" to "H;#FFFFFF;#DC143C",
    "ID" to "H;#CE1126;#FFFFFF",
    "SG" to "H;#ED2939;#FFFFFF",
    "IN" to "H;#FF9933;#FFFFFF;#138808",
    "IR" to "H;#239F40;#FFFFFF;#DA0000",
    "GR" to "H;#0D5EAF;#FFFFFF;#0D5EAF",
    "ES" to "H;#AA151B;#F1BF00;#AA151B",
    "AE" to "H;#CE1126;#FFFFFF;#00732F",
    "EG" to "H;#CE1126;#FFFFFF;#000000",
    "IQ" to "H;#CE1126;#FFFFFF;#000000",
    "LB" to "H;#EE161F;#FFFFFF;#EE161F",
    "RS" to "H;#C6363C;#FFFFFF;#0C4076",
    "SK" to "H;#FFFFFF;#0B4EA2;#EE1C25",
    "SI" to "H;#FFFFFF;#005CE5;#ED1C24",
    "MD" to "H;#0046AE;#FFD200;#CC092F",
    // vertical stripes
    "FR" to "V;#002395;#FFFFFF;#ED2939",
    "IT" to "V;#009246;#FFFFFF;#CE2B37",
    "BE" to "V;#000000;#FAE042;#ED2939",
    "RO" to "V;#002B7F;#FCD116;#CE1126",
    "IE" to "V;#169B62;#FFFFFF;#FF883E",
    "MX" to "V;#006847;#FFFFFF;#CE1126",
    "CA" to "V;#FF0000;#FFFFFF;#FF0000",
    "PT" to "V;#046A38;#DA291C",
    // nordic crosses
    "SE" to "X;#006AA7;#FECC00",
    "FI" to "X;#FFFFFF;#003580",
    "DK" to "X;#C8102E;#FFFFFF",
    "NO" to "X2;#BA0C2F;#FFFFFF;#00205B",
    "IS" to "X2;#02529C;#FFFFFF;#DC1E35",
    // centered / layered plus
    "CH" to "P;#DA291C;#FFFFFF",
    "GB" to "P2;#012169;#FFFFFF;#C8102E",
    // roundels
    "JP" to "C;#FFFFFF;#BC002D",
    "TR" to "C;#E30A17;#FFFFFF",
    "KR" to "C;#FFFFFF;#CD2E3A",
    "VN" to "C;#DA251D;#FFFF00",
    "CN" to "C;#DE2910;#FFDE00",
    "TN" to "C;#E70013;#FFFFFF",
    // specials
    "US" to "US;",
    "BR" to "BR;#009C3B;#FFDF00;#002776",
    "CZ" to "T;#FFFFFF;#D7141A;#11457E",
)

// ------------------------------------------------------------- smart lookup

/** ISO-2 codes the rows can flag (drawn design or badge fallback). */
val flagIso = flagDesign.keys

/** Token -> ISO map: English + Persian country names and 3-letter codes. */
val flagWords: Map<String, String> = mapOf(
    "usa" to "US","america" to "US","american" to "US","england" to "GB","britain" to "GB",
    "uk" to "GB","eng" to "GB","gbr" to "GB","germany" to "DE","ger" to "DE","german" to "DE","ger1" to "DE","deu" to "DE","deutschland" to "DE",
    "netherlands" to "NL","holland" to "NL","neder" to "NL","ned" to "NL","nld" to "NL",
    "france" to "FR","french" to "FR","fra" to "FR","turkey" to "TR","turkiye" to "TR","tur" to "TR",
    "russia" to "RU","rus" to "RU","sweden" to "SE","swe" to "SE","finland" to "FI","fin" to "FI",
    "switzerland" to "CH","swiss" to "CH","che" to "CH","austria" to "AT","aut" to "AT",
    "poland" to "PL","polish" to "PL","pol" to "PL","romania" to "RO","rom" to "RO","moldova" to "MD","mld" to "MD",
    "ukraine" to "UA","ukr" to "UA","canada" to "CA","can" to "CA","japan" to "JP","jpn" to "JP",
    "singapore" to "SG","sgp" to "SG","hongkong" to "HK","hkg" to "HK",
    "armenia" to "AM","arm" to "AM","georgia" to "GE","geo" to "GE","azerbaijan" to "AZ","aze" to "AZ",
    "dubai" to "AE","emirates" to "AE","uae" to "AE","spain" to "ES","esp" to "ES",
    "italy" to "IT","ita" to "IT","belgium" to "BE","bel" to "BE","denmark" to "DK","dnk" to "DK",
    "ireland" to "IE","irl" to "IE","india" to "IN","ind" to "IN","norway" to "NO","nor" to "NO",
    "serbia" to "RS","srb" to "RS","lithuania" to "LT","ltu" to "LT","australia" to "AU","aus" to "AU",
    "indonesia" to "ID","idn" to "ID","korea" to "KR","kor" to "KR","czech" to "CZ","cze" to "CZ",
    "iran" to "IR","irn" to "IR","tehran" to "IR","teh" to "IR",
    "\u0622\u0644\u0645\u0627\u0646" to "DE","\u0622\u0645\u0631\u06cc\u06a9\u0627" to "US","\u0627\u0645\u0631\u06cc\u06a9\u0627" to "US",
    "\u0627\u0646\u06af\u0644\u06cc\u0633" to "GB","\u0627\u0646\u06af\u0644\u0633\u062a\u0627\u0646" to "GB",
    "\u0647\u0644\u0646\u062f" to "NL","\u0641\u0631\u0627\u0646\u0633\u0647" to "FR","\u062a\u0631\u06a9\u06cc\u0647" to "TR",
    "\u0631\u0648\u0633\u06cc\u0647" to "RU","\u0633\u0648\u0626\u062f" to "SE","\u0641\u0646\u0644\u0627\u0646\u062f" to "FI",
    "\u0633\u0648\u0626\u06cc\u0633" to "CH","\u0627\u062a\u0631\u06cc\u0634" to "AT","\u0644\u0647\u0633\u062a\u0627\u0646" to "PL",
    "\u0631\u0648\u0645\u0627\u0646\u06cc" to "RO","\u0645\u0648\u0644\u062f\u0627\u0648\u06cc" to "MD","\u0627\u0648\u06a9\u0631\u0627\u06cc\u0646" to "UA",
    "\u06a9\u0627\u0646\u0627\u062f\u0627" to "CA","\u0698\u0627\u067e\u0646" to "JP","\u0633\u0646\u06af\u0627\u067e\u0648\u0631" to "SG",
    "\u0627\u0631\u0645\u0646\u0633\u062a\u0627\u0646" to "AM","\u06af\u0631\u062c\u0633\u062a\u0627\u0646" to "GE",
    "\u0627\u0645\u0627\u0631\u0627\u062a" to "AE","\u062f\u0628\u06cc" to "AE","\u0627\u0633\u067e\u0627\u0646\u06cc\u0627" to "ES",
    "\u0627\u06cc\u062a\u0627\u0644\u06cc\u0627" to "IT","\u0628\u0644\u0698\u06cc\u06a9" to "BE","\u062f\u0627\u0646\u0645\u0627\u0631\u06a9" to "DK",
    "\u0627\u06cc\u0631\u0644\u0646\u062f" to "IE","\u0646\u0631\u0648\u0698" to "NO","\u0635\u0631\u0628\u0633\u062a\u0627\u0646" to "RS",
    "\u0627\u0633\u062a\u0631\u0627\u0644\u06cc\u0627" to "AU","\u0627\u0646\u062f\u0648\u0646\u0632\u06cc" to "ID","\u06a9\u0631\u0647" to "KR",
    "\u0686\u06a9" to "CZ","\u0627\u06cc\u0631\u0627\u0646" to "IR","\u062a\u0647\u0631\u0627\u0646" to "IR")

/** profile.country field first, then name/address tokens, then de1.host prefixes. */
fun flagCcFor(p: com.kuva.vpn.domain.model.Profile?, name: String?, address: String?): String? {
    p?.country?.trim()?.uppercase()?.let { if (it.length == 2 && it.all { c -> c in 'A'..'Z' }) return it }
    val tokens = (((name ?: "") + " " + (address ?: ""))
        .split(Regex("[^A-Za-z\u00c0-\u00ff\u0600-\u06ff]+")))
        .filter { it.length in 2..14 }
    for (tk in tokens) flagWords[tk.lowercase()]?.let { return it }
    for (tk in tokens) {
        val up = tk.uppercase()
        if (tk.length == 2 && tk == up && up in flagIso) return up
    }
    Regex("([A-Za-z]{2})[0-9]{0,3}\\.").find(address ?: "")?.let { m ->
        val cc = m.groupValues[1].uppercase()
        if (cc in flagIso) return cc
    }
    return null
}

private val stripLogged = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

/** strip the LEADING country tokens ("us USA ", "DE GER ", "NL ") so the drawn
 *  flag REPLACES the code in the row; names without leading country tokens
 *  come back untouched and empty is never returned. */
fun flagStripLeading(name: String?): String {
    if (name == null) return ""
    // 423: normalize EVERYTHING invisible first (tabs, nbsp, bidi marks,
    // zero-width chars) - imported names use arbitrary separators and the
    // old space-only split silently failed on them
    var s: String = name
    for (ch in "\u00A0\u2007\u202F\u2009\u200A\u200E\u200F\u202A\u202B\u202C\u202D\u202E\u2066\u2067\u2068\u2069\u200B\u200C\u200D\uFEFF\t") {
        s = s.replace(ch, ' ')
    }
    s = s.trim()
    val tokens = s.split(Regex("[\\s]+"))
    var i = 0
    while (i < tokens.size) {
        val tk = tokens[i].trim(',', '-', '.', '\u2014', ' ')
        if (tk.isEmpty()) break
        val low = tk.lowercase()
        val hit = flagWords.containsKey(low) ||
            (tk.length in 2..3 && tk.uppercase() in flagIso)
        if (hit) i++ else break
    }
    if (i == 0) {
        // 423 diagnostic: leading tokens LOOK country-like but did not strip -
        // dump their codepoints once so the terminal shows the REAL characters
        val probe = tokens.take(2).joinToString(" ")
        if (probe.length in 4..8 && stripLogged.add(probe)) {
            println("[KUVA-FLAG] strip skipped: leading=\"" + probe + "\" cp=" +
                probe.map { Integer.toHexString(it.code) }.joinToString(":"))
        }
        return s
    }
    val rest = tokens.drop(i).joinToString(" ").trim()
    return rest.ifEmpty { s }
}
