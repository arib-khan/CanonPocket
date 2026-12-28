import dev.arib.canonpocket.driver.*
import java.io.File
import kotlin.random.Random

fun main(args:Array<String>){
    val patterns=listOf("white","black","random","stripe","repeat","sparse")
    val sizes=listOf(8 to 1, 128 to 3, 592 to 70,592 to 56,608 to 70)
    for((w,h) in sizes)for(pattern in patterns){
        val random=Random(w+h)
        val raw=ByteArray(w*h){i->when(pattern){
            "white"->0;"black"->255;"random"->random.nextInt(256);"stripe"->if(i%w<w/2)255 else 0
            "repeat"->i%7;else->if(i%107==0)255 else 0
        }.toByte()}
        val p=ProcessBuilder(args[0],w.toString(),h.toString()).start()
        // avoid deadlock on pipes: concurrently write raw input.
        val thread=Thread{p.outputStream.use{it.write(raw)}};thread.start()
        val ref=p.inputStream.readBytes();thread.join();check(p.waitFor()==0)
        val actual=HiScoa.compress(raw,w,h)
        check(ref.contentEquals(actual)){"Codec mismatch $pattern ${w}x$h"}
        check(actual.size%4==0)
    }
    println("PASS: ${sizes.size*patterns.size} byte-for-byte C/Kotlin compression comparisons")
    check(CaptWire.frame(0xd0a1).contentEquals(byteArrayOf(0xa1.toByte(),0xd0.toByte(),4,0)))
    val parms=CaptWire.pageParameters(Paper.A4,false)
    check(parms.size==40 && CaptWire.u16(parms,26)==592 && CaptWire.u16(parms,28)==6776 && CaptWire.u16(parms,30)==4960)
    val multi=CaptWire.pageFrame(Paper.A4,true)
    check(CaptWire.u16(multi,0)==0xd0a9 && CaptWire.u16(multi,2)==multi.size)
    val data=ByteArray(40);data[14]=3;data[18]=3;data[20]=3;data[34]=3
    val status=CaptStatus.parse(data)
    check(status.decoding==3 && status.out==3 && status.completed==3 && status.received==3)
    check(runCatching{CaptStatus.parse(byteArrayOf(1))}.isFailure)
    val compact=CaptStatus.parse(byteArrayOf(0x31,0x8a.toByte(),0,0,0x0f,0,0,0))
    check(compact.status0==0x8a31 && compact.decoding==null && compact.received==null)
    check(runCatching{CaptStatus.parse(ByteArray(9))}.isFailure)
    println("PASS: real LBP2900B 8-byte basic-status payload accepted with no fabricated counters")
    println("PASS: CAPT framing / geometry / status parsing / truncated status rejection")
    val io=object:CaptTransport{
        val queue=ArrayDeque<ByteArray>();var last=0
        override fun identify()="MFG:Canon;MDL:LBP2900;CMD:CAPT;"
        override fun write(data:ByteArray){last=CaptWire.u16(data,0);queue.add(CaptWire.frame(last,if(last==0xa0a8)ByteArray(40) else ByteArray(2)))}
        override fun read()=queue.removeFirst()
        override fun close(){}
    }
    check(CaptDriver(io,Logger{},sleep={}).probe().contains("2900"))
    val bad=object:CaptTransport{
        override fun identify()="MDL:LBP2900;"
        override fun write(data:ByteArray){}
        override fun read()=CaptWire.frame(0x1111,ByteArray(2))
        override fun close(){}
    }
    check(runCatching{CaptDriver(bad,Logger{},sleep={}).probe()}.isFailure)
    println("PASS: simulated identification/status and mismatched reply rejection (not physical testing)")
    class SimulatedPrinter(val stalled:Boolean=false,val shortAfterSetup:Boolean=false,val nError:Boolean=false,val noPaper:Boolean=false):CaptTransport {
        val frames=mutableListOf<Int>();val responses=ArrayDeque<ByteArray>()
        var received=0;var fired=false;var gpio=false
        override fun identify()="MFG:Canon;MDL:LBP2900;CMD:CAPT;"
        override fun write(data:ByteArray){
            val cmd=CaptWire.u16(data,0)
            check(CaptWire.u16(data,2)==data.size)
            frames+=cmd
            when(cmd){
                0xd0a9,0xc0a0->return
                0xc0a4->{if(!stalled)received++;return}
                0xe0a7->{fired=true}
                0xe1a2->{gpio=true}
            }
            val payload=when(cmd){
                0xa2a0->byteArrayOf(0,0,7,0)
                0xa1a1->ByteArray(if(shortAfterSetup)52 else 2)
                0xe0a0->ByteArray(if(shortAfterSetup && gpio)8 else 2).also{if(noPaper)it[0]=2}
                0xa0a8->ByteArray(if(shortAfterSetup)52 else 40).also{
                    if(nError)it[10]=0x80.toByte();if(noPaper)it[0]=2
                    it[14]=received.toByte();it[34]=received.toByte()
                    if(fired){it[18]=received.toByte();it[20]=received.toByte()}
                }
                else->ByteArray(2)
            }
            val packet=CaptWire.frame(cmd,payload)
            // Exercise the separate six-byte header and remainder convention.
            responses.add(packet.copyOfRange(0,6))
            if(packet.size>6)responses.add(packet.copyOfRange(6,packet.size))
        }
        override fun read()=responses.removeFirst()
        override fun close(){}
    }
    fun blankBands()=sequence{
        val p=Paper.A4
        for(i in 0 until p.rows step 70)yield(ByteArray(p.stride*minOf(70,p.rows-i)))
    }
    val printer=SimulatedPrinter(shortAfterSetup=true,nError=true)
    val driver=CaptDriver(printer,Logger{},sleep={})
    driver.begin();driver.page(PrintOptions(),blankBands());driver.finish()
    check(printer.frames.containsAll(listOf(0xa2a0,0xd0a9,0xc0a0,0xc0a4,0xe0a7,0xe0a9)))
    val paperOut=SimulatedPrinter(noPaper=true,nError=true)
    val failed=runCatching{CaptDriver(paperOut,Logger{},sleep={}).begin()}.exceptionOrNull()
    check(failed?.message?.contains("no paper")==true && 0xd0a9 !in paperOut.frames)
    println("PASS: nERROR bit alone does not abort; explicit no-paper still stops safely")
    val stalled=SimulatedPrinter(true);var tick=0L
    val stalledDriver=CaptDriver(stalled,Logger{},sleep={tick+=it},clock={tick})
    stalledDriver.begin()
    check(runCatching{stalledDriver.page(PrintOptions(),blankBands())}.isFailure)
    check(0xe0a7 !in stalled.frames && 0xe0a9 !in stalled.frames)
    println("PASS: simulated complete test page with observed reply lengths, split replies, and stalled decode cannot fire/complete")

}
