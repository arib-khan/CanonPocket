package dev.arib.canonpocket.document

import android.content.Context
import android.graphics.*
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import dev.arib.canonpocket.driver.*
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlin.math.*

data class LocalDocument(val name:String,val file:File,val mime:String) {
    fun delete(){file.delete()}
}
object Documents {
    private const val LIMIT=100L*1024*1024
    fun import(c:Context,uri:Uri):LocalDocument {
        val name=c.contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use {
            if(it.moveToFirst())it.getString(0) else null
        } ?: "Document"
        val mime=c.contentResolver.getType(uri)?.takeUnless{it=="application/octet-stream"} ?: when(name.substringAfterLast('.').lowercase()){
            "pdf"->"application/pdf";"txt"->"text/plain";"png","jpeg","jpg","webp","bmp"->"image/*";else->"unsupported"
        }
        require(mime=="application/pdf"||mime=="text/plain"||mime.startsWith("image/")){"Convert this document to PDF first"}
        val file=File(c.cacheDir,"input-"+UUID.randomUUID())
        try {
            c.contentResolver.openInputStream(uri)?.use { input ->
                file.outputStream().use { output -> val buffer=ByteArray(65536); var count=0L
                    while(true){val n=input.read(buffer);if(n<0)break;if(n==0)continue;count+=n;require(count<=LIMIT){"File exceeds 100 MB limit"};output.write(buffer,0,n)}
                }
            } ?: throw IOException("Cannot open selected document")
            return LocalDocument(name.take(160),file,mime)
        } catch(t:Throwable){file.delete();throw t}
    }
    fun open(doc:LocalDocument):PageSource = when {
        doc.mime=="application/pdf" -> PdfSource(doc.file)
        doc.mime=="text/plain" -> TextSource(doc.file)
        doc.mime.startsWith("image/") -> ImageSource(doc.file)
        else->throw IOException("Unsupported document")
    }
}
interface PageSource:AutoCloseable {
    val pages:Int
    fun size(page:Int):Pair<Int,Int>
    // Matrix relates source coordinate space to destination bitmap.
    fun paint(page:Int,bmp:Bitmap,matrix:Matrix)
    override fun close(){}
}
class PdfSource(file:File):PageSource {
    private val fd=ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY)
    private val pdf=try{PdfRenderer(fd)}catch(t:Throwable){fd.close();throw t}
    override val pages get()=pdf.pageCount
    override fun size(page:Int)=pdf.openPage(page).use{it.width to it.height}
    override fun paint(page:Int,bmp:Bitmap,matrix:Matrix) {
        pdf.openPage(page).use{it.render(bmp,null,matrix,PdfRenderer.Page.RENDER_MODE_FOR_PRINT)}
    }
    override fun close(){pdf.close()}
}
class ImageSource(file:File):PageSource {
    private val bitmap:Bitmap
    init {
        val options=BitmapFactory.Options().also{it.inJustDecodeBounds=true}
        BitmapFactory.decodeFile(file.path,options)
        require(options.outWidth>0&&options.outHeight>0){"Invalid or unsupported image"}
        var sample=1
        while((options.outWidth.toLong()/sample)*(options.outHeight.toLong()/sample)>8_000_000)sample*=2
        val decode=BitmapFactory.Options().also{it.inSampleSize=sample;it.inPreferredConfig=Bitmap.Config.ARGB_8888}
        bitmap=BitmapFactory.decodeFile(file.path,decode)?:throw IOException("Unable to decode image")
    }
    override val pages=1
    override fun size(page:Int)=bitmap.width to bitmap.height
    override fun paint(page:Int,bmp:Bitmap,matrix:Matrix){Canvas(bmp).drawBitmap(bitmap,matrix,Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))}
    override fun close(){bitmap.recycle()}
}
class TextSource(file:File):PageSource {
    private val paint=TextPaint(Paint.ANTI_ALIAS_FLAG).apply{textSize=12f;color=Color.BLACK}
    private val layouts:List<StaticLayout>
    init{
        require(file.length()<=2*1024*1024){"Text document exceeds 2 MB"}
        val text=file.readText(Charsets.UTF_8).replace("\t","    ")
        val layout=StaticLayout.Builder.obtain(text,0,text.length,paint,515).setAlignment(Layout.Alignment.ALIGN_NORMAL).setIncludePad(false).build()
        val list=mutableListOf<StaticLayout>();var start=0
        while(start<layout.lineCount){
            var end=start+1
            while(end<layout.lineCount && layout.getLineBottom(end)-layout.getLineTop(start)<=750)end++
            val sub=text.substring(layout.getLineStart(start),layout.getLineEnd(end-1))
            list+=StaticLayout.Builder.obtain(sub,0,sub.length,paint,515).setIncludePad(false).build()
            start=end
        }
        layouts=list.ifEmpty{listOf(StaticLayout.Builder.obtain("",0,0,paint,515).build())}
    }
    override val pages get()=layouts.size
    override fun size(page:Int)=595 to 842
    override fun paint(page:Int,bmp:Bitmap,matrix:Matrix){Canvas(bmp).apply {concat(matrix);translate(40f,40f);layouts[page].draw(this)}}
}
object TestPage:PageSource {
    override val pages=1
    override fun size(page:Int)=595 to 842
    override fun paint(page:Int,bmp:Bitmap,matrix:Matrix) {
        val canvas=Canvas(bmp);canvas.concat(matrix)
        val p=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Color.BLACK;style=Paint.Style.FILL}
        p.textSize=28f;p.typeface=Typeface.DEFAULT_BOLD;canvas.drawText("Canon Pocket",35f,75f,p)
        p.textSize=16f;p.typeface=Typeface.DEFAULT;canvas.drawText("USB CAPT hardware verification",35f,110f,p)
        p.textSize=12f;canvas.drawText("600 DPI  /  A4  /  Canon LBP2900(B)",35f,140f,p)
        p.strokeWidth=1f;p.style=Paint.Style.STROKE;canvas.drawRect(35f,165f,560f,755f,p);p.style=Paint.Style.FILL
        for(i in 0..7){p.color=Color.rgb(i*34,i*34,i*34);canvas.drawRect(50f+i*60,195f,105f+i*60,250f,p)}
        p.color=Color.BLACK
        for(i in 0..9){p.strokeWidth=(i+1)/4f;canvas.drawLine(55f,280f+i*17,530f,280f+i*17,p)}
        p.textSize=15f;canvas.drawText("If this sheet emerges, check alignment and contrast.",50f,510f,p)
        p.textSize=12f;canvas.drawText("Driver status must also report page completion.",50f,535f,p)
    }
}
object Raster {
    private val bayer=intArrayOf(0,8,2,10,12,4,14,6,3,11,1,9,15,7,13,5)
    fun matrix(source:Pair<Int,Int>, width:Int,height:Int, margin:Int, landscape:Boolean, offset:Int=0):Matrix {
        val (sw,sh)=source;require(sw>0&&sh>0)
        val m=Matrix()
        if(landscape){m.setRotate(90f);m.postTranslate(sh.toFloat(),0f)}
        val w=if(landscape)sh else sw;val h=if(landscape)sw else sh
        val fit=min((width-2f*margin)/w,(height-2f*margin)/h)
        require(fit>0)
        m.postScale(fit,fit);m.postTranslate((width-w*fit)/2f,(height-h*fit)/2f-offset)
        return m
    }
    fun bands(source:PageSource,page:Int,opts:PrintOptions,cancelled:()->Boolean):Sequence<ByteArray> = sequence {
        val p=opts.paper;val width=p.stride*8
        val margin=max(0,(opts.marginMm*600/25.4).roundToInt()-minOf(p.left,p.top))
        val dim=source.size(page)
        for(start in 0 until p.rows step 70){
            if(cancelled())throw PrintCancelled()
            val lines=minOf(70,p.rows-start)
            val bmp=Bitmap.createBitmap(width,lines,Bitmap.Config.ARGB_8888)
            try {
                bmp.eraseColor(Color.WHITE)
                source.paint(page,bmp,matrix(dim,width,p.rows,margin,opts.landscape,start))
                val packed=ByteArray(p.stride*lines);val row=IntArray(width)
                for(y in 0 until lines){
                    bmp.getPixels(row,0,width,0,y,width,1)
                    for(x in 0 until width){
                        val c=row[x]
                        val grey=(Color.red(c)*299+Color.green(c)*587+Color.blue(c)*114)/1000
                        val limit=if(opts.dither) (bayer[((start+y)%4)*4+x%4]*16+8) else 128
                        if(grey<limit){val i=y*p.stride+x/8;packed[i]=(packed[i].toInt() or (0x80 shr (x%8))).toByte()}
                    }
                }
                yield(packed)
            } finally{bmp.recycle()}
        }
    }
    fun preview(source:PageSource,page:Int,opts:PrintOptions):Bitmap {
        val bmp=Bitmap.createBitmap(500,707,Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.WHITE)
        source.paint(page,bmp,matrix(source.size(page),500,707,(opts.marginMm*500/210f).roundToInt(),opts.landscape))
        return bmp
    }
}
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
