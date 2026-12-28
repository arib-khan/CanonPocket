package dev.arib.canonpocket.queue

import android.print.*
import android.printservice.*
import android.printservice.PrintJob
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import dev.arib.canonpocket.document.LocalDocument
import dev.arib.canonpocket.driver.PrintOptions
import dev.arib.canonpocket.usb.UsbPrinter
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors

class PocketPrintService:PrintService() {
    private val importer=Executors.newSingleThreadExecutor()
    private val handler=Handler(Looper.getMainLooper())
    private val jobs=mutableMapOf<PrintJobId,String>()
    private val cancelled=mutableSetOf<PrintJobId>()
    override fun onCreatePrinterDiscoverySession():PrinterDiscoverySession = object:PrinterDiscoverySession(){
        private val id=generatePrinterId("lbp2900")
        private val refresh=object:Runnable{override fun run(){publish();handler.postDelayed(this,1500)}}
        private fun publish(){
            val d=UsbPrinter.candidate(this@PocketPrintService)
            if(d==null){removePrinters(listOf(id));return}
            val allowed=UsbPrinter.manager(this@PocketPrintService).hasPermission(d)
            val status=if(!allowed)PrinterInfo.STATUS_UNAVAILABLE else if(Engine.busy())PrinterInfo.STATUS_BUSY else PrinterInfo.STATUS_IDLE
            val caps=PrinterCapabilitiesInfo.Builder(id)
                .addMediaSize(PrintAttributes.MediaSize.ISO_A4,true)
                .addResolution(PrintAttributes.Resolution("600","600 DPI",600,600),true)
                .setMinMargins(PrintAttributes.Margins(200,200,200,200))
                .setColorModes(PrintAttributes.COLOR_MODE_MONOCHROME,PrintAttributes.COLOR_MODE_MONOCHROME)
                .build()
            val info=PrinterInfo.Builder(id,"Canon LBP2900 (USB alpha)",status).setCapabilities(caps)
                .setDescription(if(allowed)"Experimental CAPT driver" else "Open Canon Pocket to grant USB permission").build()
            addPrinters(listOf(info))
        }
        override fun onStartPrinterDiscovery(priorityList:MutableList<PrinterId>){handler.removeCallbacks(refresh);handler.post(refresh)}
        override fun onStopPrinterDiscovery(){handler.removeCallbacks(refresh)}
        override fun onValidatePrinters(printerIds:MutableList<PrinterId>){publish()}
        override fun onStartPrinterStateTracking(printerId:PrinterId){publish()}
        override fun onStopPrinterStateTracking(printerId:PrinterId){}
        override fun onDestroy(){handler.removeCallbacks(refresh)}
    }
    override fun onPrintJobQueued(printJob:PrintJob){
        val device=UsbPrinter.candidate(this)
        if(device==null||!UsbPrinter.manager(this).hasPermission(device)){printJob.fail("Connect printer and grant USB permission in Canon Pocket");return}
        if(Engine.busy()){printJob.fail("Another job is active. Retry manually later.");return}
        val descriptor=printJob.document.data?:run{printJob.fail("No printable PDF");return}
        val jobId=printJob.id
        val label=printJob.info.label
        val copies=printJob.info.copies
        if(copies !in 1..20){descriptor.close();printJob.fail("Maximum 20 copies per job");return}
        val id=UUID.randomUUID().toString()
        jobs[jobId]=id
        printJob.start()
        importer.execute{
            val f=File(cacheDir,"system-$id")
            try{
                ParcelFileDescriptor.AutoCloseInputStream(descriptor).use{input->f.outputStream().use{output->
                    val b=ByteArray(65536);var total=0L
                    while(true){val n=input.read(b);if(n<0)break;total+=n;require(total<=100L*1024*1024);output.write(b,0,n)}
                }}
                handler.post{
                    if(cancelled.remove(jobId)){f.delete();jobs.remove(jobId);printJob.cancel();return@post}
                    val spec=JobSpec(listOf(LocalDocument(label,f,"application/pdf")),PrintOptions(copies=copies),"all",id=id)
                    if(!Engine.submit(this,spec){ok,msg->
                        jobs.remove(jobId)
                        if(cancelled.remove(jobId))printJob.cancel() else if(ok)printJob.complete() else printJob.fail(msg)
                    }){f.delete();jobs.remove(jobId);printJob.fail("Another job started. Retry manually.")}
                }
            }catch(e:Exception){f.delete();handler.post{jobs.remove(jobId);if(cancelled.remove(jobId))printJob.cancel()else printJob.fail(e.message)}}
        }
    }
    override fun onRequestCancelPrintJob(printJob:PrintJob){ val id=jobs[printJob.id];if(id==null)printJob.cancel() else {cancelled.add(printJob.id);Engine.cancel(id)} }
    override fun onDestroy(){importer.shutdown();super.onDestroy()}
}
