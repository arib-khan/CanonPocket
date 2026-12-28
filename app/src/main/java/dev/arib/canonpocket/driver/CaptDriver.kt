/* SPDX-License-Identifier: GPL-3.0-or-later
 * Android adaptation of GPL captdriver: capt-command.c, capt-status.c,
 * generic-ops.c and prn_lbp2900.c (Galakhov, Gordeev et al.).
 */
package dev.arib.canonpocket.driver

import java.io.IOException
import java.util.Calendar

interface CaptTransport : AutoCloseable {
    fun write(data: ByteArray)
    fun read(): ByteArray
    fun identify(): String
}
fun interface Logger { fun log(message: String) }
class DriverException(message: String) : IOException(message)
class PrintCancelled : IOException("Cancelled; pages already in printer may still emerge")
enum class Paper(val title: String, val code: Int, val width: Int, val height: Int, val stride: Int, val rows: Int, val top: Int, val left: Int) {
    // A4 reference from CAPT page-parameter captures for closely related LBP3000;
    // same codec in upstream LBP2900. Validate geometry on actual 2900B.
    A4("A4",2,4960,7014,592,6776,120,96);
}
data class PrintOptions(val copies: Int=1, val landscape: Boolean=false, val marginMm: Int=10,
    val dither: Boolean=true, val tonerSave: Boolean=false, val reverse: Boolean=false, val paper: Paper=Paper.A4) {
    init { require(copies in 1..20 && marginMm in 5..40) }
}
object CaptWire {
    fun bytes(vararg x: Int) = ByteArray(x.size) { x[it].toByte() }
    fun word(n: Int) = bytes(n, n ushr 8)
    fun u16(b: ByteArray, i: Int): Int {
        require(i>=0 && i+1<b.size)
        return (b[i].toInt() and 255) or ((b[i+1].toInt() and 255) shl 8)
    }
    fun frame(cmd: Int, data: ByteArray=byteArrayOf()): ByteArray {
        require(cmd in 0..65535 && data.size <= 65531)
        return word(cmd)+word(data.size+4)+data
    }
    fun bcd(n:Int): Int? {
        val digit = (0..3).map { (n ushr (4*it)) and 15 }
        if(digit.any{it>9})return null
        return digit[0]+10*digit[1]+100*digit[2]+1000*digit[3]
    }
    fun pageParameters(p: Paper, save:Boolean): ByteArray {
        val head=bytes(0,0,0x30,0x2a,p.code,0,0,0,0x1c,0x1c,0x1c,0x1c,0,0x11,4,0,1,1,2,if(save)1 else 0,0,0)
        return head+word(p.top)+word(p.left)+word(p.stride)+word(p.rows)+word(p.width)+word(p.height)+bytes(0,0,1,0,0,0)
    }
    fun pageFrame(p:Paper,save:Boolean) = frame(0xd0a9, frame(0xd0a0,pageParameters(p,save))+
        frame(0xd0a4,HiScoa.parameters)+frame(0xd0a1)+frame(0xd0a2))
}
data class CaptStatus(val status0:Int, val status1:Int=0, val status2:Int=0,
                      val decoding:Int?=null, val printing:Int?=null, val out:Int?=null,
                      val completed:Int?=null, val received:Int?=null) {
    val busy get()= status0 and 0x80 != 0
    val bufferFull get()= status0 and 4 != 0
    val uninitialized get()= status0 and 0x30 != 0
    val noPaper get()= status0 and 2 != 0 || status1 and 0x4000 != 0
    // Upstream CAPT calls this nERROR and uses it as a virtual-button indication
    // on some models. Its polarity/meaning is not established on this unit.
    // Preserve it for diagnostics; it is not independently proof of a fault.
    val nErrorBit get()= status2 and 0x80 != 0
    companion object {
        fun parse(payload:ByteArray):CaptStatus {
            if(payload.size<2)throw DriverException("Short CAPT status")
            val s0=CaptWire.u16(payload,0)
            // LBP2900B hardware trace (Android 36): E0A0 legitimately
            // returns either a 6-byte or a 12-byte frame (2 or 8 payload bytes).
            // Bytes 2–7 do not contain STATUS1 or counters; those start at offset 8.
            if(payload.size==2 || payload.size==8)return CaptStatus(s0)
            if(payload.size<40)throw DriverException("Truncated extended CAPT status: ${payload.size}")
            fun w(i:Int)=CaptWire.u16(payload,i)
            return CaptStatus(s0,w(8),w(10),w(14),w(16),w(18),w(20),w(34))
        }
    }
}
class CaptDriver(private val io:CaptTransport, private val logger:Logger, private val cancelled:()->Boolean={false},
                 private val sleep:(Long)->Unit={Thread.sleep(it)}, private val clock:()->Long={System.nanoTime()/1_000_000}) {
    private var job:Int?=null
    private var lastStatus:CaptStatus?=null
    private var packets=0
    private var cleanupMode=false
    private fun checkCancel() { if(!cleanupMode && cancelled())throw PrintCancelled() }
    private fun hex(i:Int)=i.toString(16).padStart(4,'0')
    private fun send(cmd:Int, data:ByteArray=byteArrayOf()) {
        checkCancel()
        if(cmd!=0xc0a0)logger.log("TX ${hex(cmd)} (${data.size+4} bytes)")
        io.write(CaptWire.frame(cmd,data))
    }
    private fun request(cmd:Int,data:ByteArray=byteArrayOf()):ByteArray {
        send(cmd,data)
        var response=io.read()
        // CAPT specification: first six bytes, then remaining payload. Android bulk reads
        // may coalesce them; never issue a second request until reply is validated.
        if(response.size<6 || CaptWire.u16(response,0)!=cmd)throw DriverException("Invalid reply to ${hex(cmd)}: ${response.size} bytes; prefix="+response.take(6).joinToString(" "){"%02x".format(it.toInt() and 255)})
        val declared=CaptWire.u16(response,2)
        val alt=CaptWire.bcd(declared)
        if(declared<6)throw DriverException("Invalid CAPT reply size $declared")
        val max=maxOf(declared,alt?:0)
        while(response.size!=declared && response.size!=alt) {
            checkCancel()
            if(response.size>=max)throw DriverException("Unexpected CAPT reply length ${response.size}; expected $declared")
            val more=io.read()
            if(more.isEmpty() || response.size+more.size>max)throw DriverException("Incomplete CAPT reply")
            response+=more
        }
        logger.log("RX ${hex(cmd)} (${response.size} bytes; declared=$declared${if(response.size!=declared) " BCD" else ""})")
        // Status/control replies contain protocol metadata, not document raster.
        if(cmd==0xe0a0||cmd==0xa0a8||cmd==0xa2a0)
            logger.log("RX ${hex(cmd)} raw: "+response.take(96).joinToString(" "){"%02x".format(it.toInt() and 255)})
        return response.copyOfRange(4,response.size)
    }
    private fun status(extended:Boolean=false):CaptStatus {
        val short=CaptStatus.parse(request(0xe0a0))
        val prev=lastStatus
        val s=if(extended || short.status0 and 0x100!=0) CaptStatus.parse(request(0xa0a8))
            else if(short.decoding!=null)short else prev?.copy(status0=short.status0)?:short
        if(extended && (s.decoding==null || s.received==null))throw DriverException("Extended status lacked page counters")
        lastStatus=s
        logger.log("State f0=${hex(s.status0)} f1=${hex(s.status1)} f2=${hex(s.status2)} nERROR=${s.nErrorBit} decode=${s.decoding} received=${s.received} out=${s.out} complete=${s.completed}")
        return s
    }
    private fun waitStatus(phase:String, extended:Boolean=true, failOnNoPaper:Boolean=true, predicate:(CaptStatus)->Boolean):CaptStatus {
        val deadline=clock()+90_000
        repeat(90) {
            checkCancel()
            val s=status(extended)
            if(failOnNoPaper && s.noPaper)throw DriverException("Printer reports no paper ($phase)")
            // Do not abort solely on nERROR: upstream LBP2900 waits on BUSY,
            // buffer state, no-paper bits, and the actual page counters.
            if(predicate(s))return s
            if(clock()>=deadline)throw DriverException("Timeout waiting for $phase; check printer indicator lights, paper and cover; output unconfirmed")
            sleep(1000)
        }
        throw DriverException("Timeout waiting for $phase; check printer indicator lights, paper and cover; output unconfirmed")
    }
    private fun ready()=waitStatus("ready",false){!it.busy}
    fun probe():String {
        val id=io.identify()
        // An exact USB product match is also mandatory in the USB transport.
        if(!id.contains("LBP2900",ignoreCase=true))throw DriverException("Unsupported IEEE 1284 printer ID")
        logger.log("IEEE 1284: "+id.split(';').filter{it.startsWith("MFG:",true)||it.startsWith("MDL:",true)||it.startsWith("CMD:",true)}.joinToString(";").take(160))
        request(0xa1a1)
        sleep(1000)
        status(true)
        return id
    }
    private fun setup(stage:Int,page:Int) {
        val c=Calendar.getInstance()
        val head=CaptWire.bytes(0,0,0,0,page,page ushr 8,0,0,0,0,0,0,0,0,0,0,stage,1,
            job?:error("No job"),(job?:0) ushr 8,0xc4,0xff,0x88,0xff,
            c.get(Calendar.YEAR)-1900,(c.get(Calendar.YEAR)-1900) ushr 8,c.get(Calendar.MONTH),c.get(Calendar.DAY_OF_MONTH),
            c.get(Calendar.HOUR_OF_DAY),c.get(Calendar.MINUTE),c.get(Calendar.SECOND),1)
        request(0xe1a1,head+ByteArray(40))
    }
    fun begin() {
        probe()
        request(0xa3a2)
        val b=request(0xa2a0,CaptWire.bytes(0,0,0x1e,0,0,0,0,0))
        if(b.size<4)throw DriverException("Job begin response has no job identifier")
        job=CaptWire.u16(b,2)
        // This is the sequence used by upstream LBP2900 job_prologue.
        request(0xe1a2,CaptWire.bytes(0x13,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0))
        ready(); setup(1,0); ready()
        logger.log("Job initialized; hardware response verified")
    }
    fun page(options:PrintOptions, bands:Sequence<ByteArray>, onBand:(Int)->Unit={}) {
        val p=options.paper
        var before=status(true)
        if(before.uninitialized) {
            request(0xe0a3);request(0xe0a2);request(0xe0a4);ready()
            request(0xe0a5,CaptWire.bytes(0xee,0xdb,0xea,0xad)+ByteArray(12));ready()
        }
        before=waitStatus("page buffer"){!it.bufferFull && !it.busy}
        val previousDecode=before.decoding ?: throw DriverException("No initial page counter")
        logger.log("TX d0a9 page parameters");io.write(CaptWire.pageFrame(p,options.tonerSave))
        packets=0
        var count=0
        for(raw in bands) {
            checkCancel()
            val lines=minOf(70,p.rows-count*70)
            if(lines<=0 || raw.size!=p.stride*lines)throw DriverException("Incorrect raster band $count")
            val compressed=NativeCodec.compress(raw,p.stride,lines)
            var pos=0
            while(pos<compressed.size) {
                packets++
                if(packets%16==0)ready()
                val end=minOf(pos+0xff00,compressed.size)
                send(0xc0a0,compressed.copyOfRange(pos,end));pos=end
            }
            onBand(++count)
        }
        if(count!=(p.rows+69)/70)throw DriverException("Incomplete raster")
        send(0xc0a4)
        logger.log("Raster transmitted; printer output not yet confirmed")
        val decoded=waitStatus("page decode") {
            it.decoding!=null && it.decoding!=previousDecode && it.received==it.decoding
        }.decoding!!
        setup(2,decoded);ready()
        request(0xe0a7,CaptWire.word(decoded));ready()
        setup(6,decoded)
        waitStatus("paper output"){it.out==decoded}
        logger.log("Printer reported page output counter $decoded")
    }
    fun finish() {
        val completed=waitStatus("page completion"){it.completed!=null && it.completed==it.decoding}.completed!!
        setup(4,completed);request(0xe0a9,CaptWire.word(job?:error("No job")))
        job=null; logger.log("Job end acknowledged by CAPT")
    }
    fun cancelBestEffort() {
        val id=job?:return
        cleanupMode=true
        try {
            val s=status(true)
            request(0xe1a2,ByteArray(12))
            setup(4,s.completed?:0)
            request(0xe0a9,CaptWire.word(id))
            logger.log("Cancel/end acknowledged; previously sent pages may still print")
        } catch(e:Exception) {logger.log("Cleanup not confirmed: ${e.message}")}
        finally {cleanupMode=false;job=null}
    }
}
