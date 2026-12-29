package dev.arib.canonpocket.document

fun pageSelection(expression:String,count:Int,reverse:Boolean=false):List<Int> {
    require(count in 1..1000){"Supported document length is 1–1000 pages"}
    val values=linkedSetOf<Int>()
    val s=expression.trim().lowercase()
    if(s.isEmpty()||s=="all")values.addAll(1..count)
    else if(s=="odd")values.addAll((1..count).filter{it%2==1})
    else if(s=="even")values.addAll((1..count).filter{it%2==0})
    else for(part in s.split(',')){
        val range=part.trim().split('-');require(range.size in 1..2){"Invalid page range"}
        val start=range[0].trim().toIntOrNull()?:error("Invalid page number")
        val end=if(range.size==2)range[1].trim().toIntOrNull()?:error("Invalid range") else start
        require(start in 1..count && end in start..count){"Page range must be within 1–$count"}
        values.addAll(start..end)
    }
    require(values.isNotEmpty()){"No pages selected"}
    return values.map{it-1}.let{if(reverse)it.reversed() else it}
}

// Even sheets first, odd paired sides after a manual reload. An unpaired final
// odd page is printed separately on a fresh sheet, never on the returned stack.
data class DuplexPlan(val even:List<Int>, val pairedOdd:List<Int>, val finalOdd:List<Int>) {
    fun first(reverse:Boolean)=if(reverse)even.reversed() else even
    fun second(reverse:Boolean)=if(reverse)pairedOdd.reversed() else pairedOdd
}
fun duplexPlan(count:Int):DuplexPlan {
    require(count in 2..1000){"Manual duplex requires 2–1000 pages"}
    return DuplexPlan((2..count step 2).toList(), (1..(count/2*2-1) step 2).toList(),
        if(count%2==1)listOf(count)else emptyList())
}
