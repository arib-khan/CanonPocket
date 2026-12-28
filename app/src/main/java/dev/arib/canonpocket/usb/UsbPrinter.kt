package dev.arib.canonpocket.usb

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.hardware.usb.*
import android.os.Build
import dev.arib.canonpocket.driver.*
import java.io.IOException

object UsbPrinter {
    const val PERMISSION="dev.arib.canonpocket.USB_PERMISSION"
    fun manager(c:Context)=c.getSystemService(Context.USB_SERVICE) as UsbManager
    fun devices(c:Context)=manager(c).deviceList.values.sortedBy{it.deviceId}
    fun supported(d:UsbDevice)=d.vendorId==0x04a9 && d.productId==0x2676
    fun candidate(c:Context)=devices(c).firstOrNull(::supported)
    fun request(c:Context,d:UsbDevice) {
        val flags=PendingIntent.FLAG_UPDATE_CURRENT or (if(Build.VERSION.SDK_INT>=31)PendingIntent.FLAG_MUTABLE else 0)
        manager(c).requestPermission(d,PendingIntent.getBroadcast(c,0,Intent(PERMISSION).setPackage(c.packageName),flags))
    }
    fun describe(c:Context):String=buildString{
        appendLine("USB host: "+c.packageManager.hasSystemFeature("android.hardware.usb.host"))
        val all=devices(c)
        if(all.isEmpty())appendLine("No USB devices detected")
        for(d in all){
            appendLine("VID=%04x PID=%04x class=%d permission=%s".format(d.vendorId,d.productId,d.deviceClass,manager(c).hasPermission(d)))
            for(i in 0 until d.interfaceCount){
                val f=d.getInterface(i);appendLine("Interface ${f.id} alt=${f.alternateSetting} class=${f.interfaceClass} subclass=${f.interfaceSubclass} protocol=${f.interfaceProtocol}")
                for(j in 0 until f.endpointCount){
                    val e=f.getEndpoint(j);appendLine("  Endpoint 0x%02x %s type=%d max=%d".format(e.address,if(e.direction==UsbConstants.USB_DIR_IN)"IN" else "OUT",e.type,e.maxPacketSize))
                }
            }
        }
    }
    fun open(c:Context,logger:Logger):AndroidUsbTransport {
        val d=candidate(c)?:throw IOException("Connect the Canon LBP2900B via USB OTG")
        val m=manager(c)
        if(!m.hasPermission(d))throw IOException("Grant USB permission first")
        val choices=(0 until d.interfaceCount).map{d.getInterface(it)}.filter { f ->
            f.interfaceClass==UsbConstants.USB_CLASS_PRINTER || f.interfaceClass==UsbConstants.USB_CLASS_VENDOR_SPEC
        }.mapNotNull { f ->
            val endpoints=(0 until f.endpointCount).map{f.getEndpoint(it)}.filter{it.type==UsbConstants.USB_ENDPOINT_XFER_BULK}
            val input=endpoints.firstOrNull{it.direction==UsbConstants.USB_DIR_IN}
            val output=endpoints.firstOrNull{it.direction==UsbConstants.USB_DIR_OUT}
            if(input!=null&&output!=null)Triple(f,input,output)else null
        }.sortedByDescending{it.first.interfaceClass==UsbConstants.USB_CLASS_PRINTER}
        val (iface,input,output)=choices.firstOrNull()?:throw IOException("No bidirectional printer USB interface")
        val connection=m.openDevice(d)?:throw IOException("Android could not open the device")
        try {
            if(!connection.claimInterface(iface,true))throw IOException("Could not claim USB interface")
            if(iface.alternateSetting!=0 && !connection.setInterface(iface))throw IOException("Unable to select alternate interface")
            logger.log("Claimed interface ${iface.id}, IN=${input.address}, OUT=${output.address}")
            val raw=connection.rawDescriptors
            logger.log("Raw descriptors: "+raw.take(256).joinToString(" "){"%02x".format(it.toInt() and 255)})
            return AndroidUsbTransport(connection,iface,input,output,logger)
        }catch(e:Exception){connection.close();throw e}
    }
}
class AndroidUsbTransport(private val connection:UsbDeviceConnection,private val iface:UsbInterface,
                          private val input:UsbEndpoint,private val output:UsbEndpoint,private val log:Logger):CaptTransport {
    var txBytes=0L;private set
    var rxBytes=0L;private set
    private var closed=false
    @Synchronized override fun identify():String {
        check(!closed)
        val b=ByteArray(1024)
        // USB Printer Class GET_DEVICE_ID, recipient interface, class, IN.
        val n=connection.controlTransfer(0xa1,0,0,(iface.id shl 8) or iface.alternateSetting,b,b.size,5000)
        if(n<2)throw IOException("GET_DEVICE_ID failed ($n)")
        val size=((b[0].toInt() and 255) shl 8) or (b[1].toInt() and 255)
        if(size<2 || size>n)throw IOException("Malformed IEEE 1284 device ID ($size/$n)")
        return String(b,2,size-2,Charsets.US_ASCII).trimEnd('\u0000')
    }
    @Synchronized override fun write(data:ByteArray){
        check(!closed)
        var offset=0
        while(offset<data.size){
            val n=connection.bulkTransfer(output,data,offset,minOf(4096,data.size-offset),10000)
            if(n<=0 || n>data.size-offset)throw IOException("USB OUT timed out or detached after $offset/${data.size}")
            offset+=n; txBytes+=n
        }
    }
    @Synchronized override fun read():ByteArray {
        check(!closed)
        val b=ByteArray(16384)
        val n=connection.bulkTransfer(input,b,b.size,15000)
        if(n<=0)throw IOException("USB IN timed out or detached ($n)")
        rxBytes+=n
        return b.copyOf(n)
    }
    @Synchronized override fun close(){
        if(!closed){closed=true;runCatching{connection.releaseInterface(iface)};connection.close()
            log.log("USB closed. TX=$txBytes bytes RX=$rxBytes bytes")}
    }
}
