package dev.arib.canonpocket.queue

import android.content.Context
import android.content.Intent
import android.app.*
import android.os.*
import dev.arib.canonpocket.document.*
import dev.arib.canonpocket.driver.*
import dev.arib.canonpocket.usb.UsbPrinter
import java.util.concurrent.Executors
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.UUID

data class JobSpec(val docs:List<LocalDocument>,val opts:PrintOptions,val range:String,
                   val test:Boolean=false,val id:String=UUID.randomUUID().toString(),
                   val keepDocuments:Boolean=false,val completion:((Boolean,String)->Unit)?=null) {
    val title get()=if(test)"Hardware test page" else docs.joinToString(", "){it.name}.take(100)
}
data class JobState(val title:String="No active job", val phase:String="Idle", val done:Int=0,val total:Int=0,val busy:Boolean=false)
object Engine {
    private val executor=Executors.newSingleThreadExecutor()
    private val active=AtomicBoolean(false)
    private val cancel=AtomicBoolean(false)
    @Volatile var state=JobState();private set
    @Volatile private var activeId:String?=null
    private val logLines=ArrayDeque<String>()
    @Synchronized fun log(message:String) {
        logLines.addLast(java.text.SimpleDateFormat("HH:mm:ss",java.util.Locale.US).format(java.util.Date())+"  "+message.take(400))
        while(logLines.size>500)logLines.removeFirst()
    }
    @Synchronized fun report()=logLines.joinToString("\n")
    @Synchronized fun clearLog(){logLines.clear()}
    fun busy()=active.get()
    fun cancel(id:String?=null){if(id==null||activeId==id)cancel.set(true)}
    private fun prefs(c:Context)=c.getSharedPreferences("jobs",Context.MODE_PRIVATE)
    fun recover(c:Context){
        if(!active.get()&&prefs(c).getBoolean("active",false)){
            appendHistory(c,"Interrupted job | Output unconfirmed. Review printer before retrying.")
            prefs(c).edit().putBoolean("active",false).apply()
        }
    }
    fun history(c:Context)=prefs(c).getString("history","")?.lines()?.filter{it.isNotBlank()}?:emptyList()
    fun clearHistory(c:Context){prefs(c).edit().remove("history").apply()}
    private fun appendHistory(c:Context,line:String){
        if(!c.getSharedPreferences("settings",Context.MODE_PRIVATE).getBoolean("history",true))return
        prefs(c).edit().putString("history",(listOf(line)+history(c)).take(40).joinToString("\n")).apply()
    }
    fun submit(c:Context,spec:JobSpec,done:(Boolean,String)->Unit={_,_->}):Boolean {
        if(ManualDuplex.active()&&!spec.keepDocuments)return false
        if(!active.compareAndSet(false,true))return false
        val context=c.applicationContext
        cancel.set(false);activeId=spec.id
        state=JobState(spec.title,"Preparing document",busy=true)
        prefs(context).edit().putBoolean("active",true).apply()
        executor.execute{
            var ok=false;var final="Completion unconfirmed"
            val plans=mutableListOf<Pair<PageSource,List<Int>>>()
            var wake: PowerManager.WakeLock?=null
            try{
                wake=context.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"CanonPocket:Print").apply{setReferenceCounted(false);acquire(60*60*1000L)}
                if(spec.test)plans+=TestPage to listOf(0)
                else for(doc in spec.docs){
                    val source=Documents.open(doc)
                    try{plans+=source to pageSelection(spec.range,source.pages,spec.opts.reverse)}catch(t:Throwable){source.close();throw t}
                }
                val total=plans.sumOf{it.second.size}*spec.opts.copies
                require(total in 1..1000){"Job must contain 1–1000 total pages"}
                state=state.copy(phase="Opening USB printer",total=total)
                UsbPrinter.open(context,Logger(::log)).use{usb->
                    val driver=CaptDriver(usb,Logger(::log),{cancel.get()})
                    try{
                        driver.begin()
                        var n=0
                        for(copy in 1..spec.opts.copies)for((source,selection)in plans)for(page in selection){
                            state=state.copy(phase="Rendering and transmitting page ${n+1}")
                            driver.page(spec.opts,Raster.bands(source,page,spec.opts){cancel.get()}) { band ->
                                state=state.copy(phase="Page ${n+1}: band $band / ${(spec.opts.paper.rows+69)/70}")
                            }
                            state=state.copy(done=++n,phase="Printer reported paper output")
                        }
                        state=state.copy(phase="Waiting for CAPT job completion")
                        driver.finish();ok=true;final="Printer reported job completed"
                    } catch(e:Exception){
                        // A broken frame/USB stream cannot safely be reused. Best-effort cancel
                        // only when the user explicitly cancelled; never automatically resend.
                        if(e is PrintCancelled)driver.cancelBestEffort()
                        throw e
                    }
                }
            }catch(e:Throwable){
                final=if(e is PrintCancelled) "Cancelled — output may be incomplete" else "Failed / output unconfirmed: ${e.message?:e.javaClass.simpleName}"
                log(final)
            } finally {
                wake?.let{if(it.isHeld)it.release()}
                plans.forEach{runCatching{it.first.close()}};if(!spec.keepDocuments)spec.docs.forEach{it.delete()}
                appendHistory(context,"${java.text.SimpleDateFormat("yyyy-MM-dd HH:mm",java.util.Locale.US).format(java.util.Date())} | ${spec.title} | $final")
                prefs(context).edit().putBoolean("active",false).apply()
                state=state.copy(phase=final,busy=false);activeId=null;active.set(false)
                Handler(Looper.getMainLooper()).post{done(ok,final)}
            }
        }
        return true
    }
    fun probe(c:Context,done:(String)->Unit){
        if(!active.compareAndSet(false,true)){done("A print job is active");return}
        val context=c.applicationContext
        executor.execute{
            val result=try{UsbPrinter.open(context,Logger(::log)).use{CaptDriver(it,Logger(::log)).probe()};"CAPT identification and status received"}
            catch(e:Exception){"Probe failed: ${e.message}"}
            log(result);active.set(false);Handler(Looper.getMainLooper()).post{done(result)}
        }
    }
}
class PrintWorker:Service() {
    companion object{
        @Volatile private var pending:JobSpec?=null
        @Synchronized fun launch(c:Context,s:JobSpec):Boolean{
            if(Engine.busy()||pending!=null||(ManualDuplex.active()&&!s.keepDocuments))return false
            pending=s
            return try{c.startForegroundService(Intent(c,PrintWorker::class.java));true}
            catch(e:Exception){pending=null;false}
        }
    }
    private val handler=Handler(Looper.getMainLooper())
    private val tick=object:Runnable{
        override fun run(){if(Engine.busy()) {notifyState();handler.postDelayed(this,1000)}}
    }
    private fun notification():Notification{
        val action=PendingIntent.getService(this,1,Intent(this,PrintWorker::class.java).setAction("cancel"),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val open=PendingIntent.getActivity(this,2,Intent(this,dev.arib.canonpocket.ui.MainActivity::class.java),PendingIntent.FLAG_IMMUTABLE)
        val s=Engine.state
        return Notification.Builder(this,"printing").setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(s.title).setContentText(s.phase).setContentIntent(open).setOngoing(true)
            .setProgress(s.total,s.done,s.total==0).addAction(Notification.Action.Builder(null,"Cancel",action).build()).build()
    }
    private fun notifyState(){getSystemService(NotificationManager::class.java).notify(100,notification())}
    override fun onCreate(){
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("printing","USB printing",NotificationManager.IMPORTANCE_LOW))
    }
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int{
        if(intent?.action=="cancel"){Engine.cancel();return START_NOT_STICKY}
        val spec=synchronized(Companion){pending.also{pending=null}}
        try{startForeground(100,notification())}catch(e:Exception){if(spec?.keepDocuments!=true)spec?.docs?.forEach{it.delete()};spec?.completion?.invoke(false,"Foreground service could not start");Engine.log("Foreground service could not start: ${e.message}");stopSelf();return START_NOT_STICKY}
        if(spec==null){stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();return START_NOT_STICKY}
        if(!Engine.submit(this,spec){ok,result->handler.removeCallbacks(tick);stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();spec.completion?.invoke(ok,result)}){
            if(!spec.keepDocuments)spec.docs.forEach{it.delete()};spec.completion?.invoke(false,"Another print job is active");stopForeground(STOP_FOREGROUND_REMOVE);stopSelf()
        }else handler.post(tick)
        return START_NOT_STICKY
    }
    override fun onBind(intent:Intent?)=null
    override fun onDestroy(){handler.removeCallbacks(tick);super.onDestroy()}
}
