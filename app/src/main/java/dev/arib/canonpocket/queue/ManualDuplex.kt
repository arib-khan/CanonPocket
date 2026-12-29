package dev.arib.canonpocket.queue

import android.content.Context
import dev.arib.canonpocket.document.*
import dev.arib.canonpocket.driver.PrintOptions

/** Process-local session. Never resumes automatically after interruption or process death. */
object ManualDuplex {
    enum class Stage { EVEN, PRINTING_EVEN, RELOAD, PRINTING_ODD, FRESH, PRINTING_LAST, DONE, FAILED }
    data class Session(val doc:LocalDocument,val options:PrintOptions,val plan:DuplexPlan,
        val stage:Stage=Stage.EVEN,val firstReverse:Boolean=false,val secondReverse:Boolean=true,val note:String="")
    var session:Session?=null; private set
    fun active()=session?.stage?.let{it!=Stage.DONE&&it!=Stage.FAILED}==true
    fun begin(doc:LocalDocument,options:PrintOptions,count:Int,firstReverse:Boolean,secondReverse:Boolean){
        check(!active())
        session=Session(doc,options.copy(copies=1,reverse=false),duplexPlan(count),firstReverse=firstReverse,secondReverse=secondReverse)
    }
    fun setSecondReverse(value:Boolean){session?.takeIf{it.stage==Stage.RELOAD}?.let{session=it.copy(secondReverse=value)}}
    fun start(c:Context):Boolean{
        val s=session?:return false
        val (pages,printing,next)=when(s.stage){
            Stage.EVEN->Triple(s.plan.first(s.firstReverse),Stage.PRINTING_EVEN,Stage.RELOAD)
            Stage.RELOAD->Triple(s.plan.second(s.secondReverse),Stage.PRINTING_ODD,if(s.plan.finalOdd.isEmpty())Stage.DONE else Stage.FRESH)
            Stage.FRESH->Triple(s.plan.finalOdd,Stage.PRINTING_LAST,Stage.DONE)
            else->return false
        }
        session=s.copy(stage=printing)
        val launched=PrintWorker.launch(c,JobSpec(listOf(s.doc),s.options,pages.joinToString(","),keepDocuments=true,completion={ok,result->
            session=s.copy(stage=if(ok)next else Stage.FAILED,note=result)
            if(!ok||next==Stage.DONE)s.doc.delete()
        }))
        if(!launched)session=s
        return launched
    }
    fun discard(){
        val s=session?:return
        if(s.stage in listOf(Stage.PRINTING_EVEN,Stage.PRINTING_ODD,Stage.PRINTING_LAST))return
        s.doc.delete();session=null
    }
}
