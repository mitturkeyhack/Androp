package com.erkamyazilim.androp.link

/** Dosya sistemlerinin yasakladığı karakterler ve yazı yönünü ters çevirip uzantıyı gizleyenler ("fotogpj.exe" oyunu). */
val unsafeName=Regex("""[\\/:*?"<>|\x00-\x1F\x7F-\x9F\u061C\u200E\u200F\u202A-\u202E\u2066-\u2069]""")
/** Adı [max] bayta indirir; uzantı durur, harf ortadan bölünmez. Mac'in ayrık yazdığı ş, ğ gibi harfler birleştirilir. */
fun shortName(raw:String,max:Int=200):String {
    val name=java.text.Normalizer.normalize(raw,java.text.Normalizer.Form.NFC)
    val bytes=name.toByteArray()
    if(bytes.size<=max) return name
    if(max<=0) return ""
    val end=name.substringAfterLast('.',"")
    val ext=if(end.isNotEmpty() && end.none { it.isWhitespace() } && end.toByteArray().size<=20) ".$end" else ""
    val suffix=ext.takeIf { it.toByteArray().size<=max }.orEmpty()
    var n=max-suffix.toByteArray().size
    // Devam baytlarını geçip son harfin başına dön.
    while(n>0 && bytes[n].toInt() and 192==128) n--
    return String(bytes,0,n,Charsets.UTF_8).trimEnd(' ','.')+suffix
}
