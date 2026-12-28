package dev.arib.canonpocket.ui

import android.app.*
import android.content.*
import android.content.res.Configuration
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.hardware.usb.UsbManager
import android.net.Uri
import android.os.*
import android.print.PrintManager
import android.provider.Settings
import android.view.*
import android.widget.*
import dev.arib.canonpocket.document.*
import dev.arib.canonpocket.driver.*
import dev.arib.canonpocket.queue.*
import dev.arib.canonpocket.usb.UsbPrinter
import java.util.concurrent.Executors

class MainActivity:Activity(){
    private val executor=Executors.newSingleThreadExecutor()
    private val handler=Handler(Looper.getMainLooper())
    private var current="Home"
    private val docs=mutableListOf<LocalDocument>()
    private var opts=PrintOptions()
    private var range="all"
    private var previewPage=0
    private var previewBitmap:Bitmap?=null
    private var previewGeneration=0
    private lateinit var shell:LinearLayout
    private lateinit var body:LinearLayout
    private var statusLine:TextView?=null
    private var jobLine:TextView?=null
    private var detailLine:TextView?=null
    private var progress:ProgressBar?=null
    private var dark=false
    private val bg get()=if(dark)0xff101817.toInt() else 0xfff4f7f5.toInt()
    private val surface get()=if(dark)0xff1e2b28.toInt() else Color.WHITE
    private val ink get()=if(dark)0xffe8f4ef.toInt() else 0xff172d27.toInt()
    private val muted get()=if(dark)0xffa8bcb5.toInt() else 0xff52665d.toInt()
    private val accent get()=if(dark)0xff8dd6b9.toInt() else 0xff176650.toInt()
    private val stroke get()=if(dark)0xff33443e.toInt() else 0xffdbe5df.toInt()
    private val receiver=object:BroadcastReceiver(){
        override fun onReceive(c:Context?,i:Intent?){
            when(i?.action){
                UsbPrinter.PERMISSION -> {val ok=i.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED,false); Engine.log(if(ok)"USB permission granted" else "USB permission denied");toast(if(ok)"USB access granted" else "USB access denied")}
                UsbManager.ACTION_USB_DEVICE_ATTACHED->Engine.log("USB attached")
                UsbManager.ACTION_USB_DEVICE_DETACHED->{Engine.log("USB detached");if(Engine.busy())Engine.cancel()}
            }
            refreshStatus()
            if(current=="Printer"||current=="Diagnostics")render()
        }
    }
    private val poll=object:Runnable{override fun run(){refreshStatus();handler.postDelayed(this,800)}}
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        dark=resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK==Configuration.UI_MODE_NIGHT_YES
        Engine.recover(this)
        val filter=IntentFilter().apply{addAction(UsbPrinter.PERMISSION);addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED);addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)}
        if(Build.VERSION.SDK_INT>=33)registerReceiver(receiver,filter,Context.RECEIVER_NOT_EXPORTED)else @Suppress("DEPRECATION") registerReceiver(receiver,filter)
        if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED)requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),12)
        render();handleShare(intent);handler.post(poll)
        executor.execute { cacheDir.listFiles()?.filter{(it.name.startsWith("input-")||it.name.startsWith("system-")) && System.currentTimeMillis()-it.lastModified()>86_400_000}?.forEach{it.delete()} }
    }
    override fun onNewIntent(intent:Intent){super.onNewIntent(intent);handleShare(intent)}
    private fun handleShare(i:Intent?){
        @Suppress("DEPRECATION")
        val uris=when(i?.action){
            Intent.ACTION_SEND -> listOfNotNull(i.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))
            Intent.ACTION_SEND_MULTIPLE -> i.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)?.toList()?:emptyList()
            else->emptyList()
        }
        if(uris.isNotEmpty())importUris(uris)
    }
    private fun dp(n:Int)=(n*resources.displayMetrics.density).toInt()
    private fun round(fill:Int,r:Int=16,border:Int?=null)=GradientDrawable().apply{setColor(fill);cornerRadius=dp(r).toFloat();if(border!=null)setStroke(dp(1),border)}
    private fun text(s:String,size:Float=16f,color:Int=ink,bold:Boolean=false)=TextView(this).apply{text=s;textSize=size;setTextColor(color);if(bold)setTypeface(null,Typeface.BOLD);includeFontPadding=true}
    private fun column()=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
    private fun horizontal()=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL}
    private fun add(v:View,margin:Int=8){body.addView(v,LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(margin)})}
    private fun card():LinearLayout=column().apply{background=round(surface,18,stroke);setPadding(dp(18),dp(17),dp(18),dp(17));add(this,12)}
    private fun button(label:String,primary:Boolean=true,action:()->Unit)=TextView(this).apply{
        text=label;textSize=15f;setTypeface(null,Typeface.BOLD);gravity=Gravity.CENTER;setTextColor(if(primary){if(dark)0xff12392b.toInt()else Color.WHITE}else accent);background=round(if(primary)accent else surface,12,if(primary)null else stroke)
        minHeight=dp(48);setPadding(dp(12),dp(8),dp(12),dp(8));isClickable=true;isFocusable=true;setOnClickListener{action()}
        accessibilityDelegate=object:View.AccessibilityDelegate(){override fun onInitializeAccessibilityNodeInfo(host:View,info:android.view.accessibility.AccessibilityNodeInfo){super.onInitializeAccessibilityNodeInfo(host,info);info.className="android.widget.Button"}}
    }
    private fun LinearLayout.line(s:String,size:Float=15f,color:Int=muted,bold:Boolean=false){addView(text(s,size,color,bold),LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(8)})}
    private fun LinearLayout.action(s:String,primary:Boolean=true,fn:()->Unit){addView(button(s,primary,fn),LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(8)})}
    private fun title(s:String,sub:String){add(text(s,32f,ink,true),4);add(text(sub,15f,muted),16)}
    private fun go(s:String){current=s;render()}
    private fun toast(s:String){Toast.makeText(this,s,Toast.LENGTH_LONG).show()}
    private fun render(){
        previewGeneration++;previewBitmap?.recycle();previewBitmap=null
        statusLine=null;jobLine=null;detailLine=null;progress=null
        shell=column().apply{setBackgroundColor(bg)}
        // Handle system bar insets with a single padded root for API 35 edge-to-edge.
        shell.setOnApplyWindowInsetsListener{v,insets->
            @Suppress("DEPRECATION")
            v.setPadding(insets.systemWindowInsetLeft,insets.systemWindowInsetTop,insets.systemWindowInsetRight,insets.systemWindowInsetBottom)
            insets
        }
        window.statusBarColor=bg;window.navigationBarColor=bg
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility=if(dark)0 else View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        val scroll=ScrollView(this).apply{isFillViewport=true;clipToPadding=false}
        body=column().apply{setPadding(dp(20),dp(20),dp(20),dp(20))}
        scroll.addView(body);shell.addView(scroll,LinearLayout.LayoutParams(-1,0,1f))
        val nav=horizontal().apply{setBackgroundColor(surface);setPadding(dp(4),dp(6),dp(4),dp(6))}
        for(s in listOf("Home","Printer","Queue","Settings")){
            val label=when(s){"Home"->"Home";"Printer"->"Printer";"Queue"->"Jobs";else->"Settings"}
            val v=text(label,13f,if(current==s)accent else muted,current==s).apply{gravity=Gravity.CENTER;minHeight=dp(48);setOnClickListener{go(s)};isFocusable=true
                if(current==s)background=round(if(dark)0xff293e35.toInt()else 0xffe5f2eb.toInt(),12)}
            nav.addView(v,LinearLayout.LayoutParams(0,-2,1f).apply{marginStart=dp(2);marginEnd=dp(2)})
        }
        shell.addView(nav);setContentView(shell)
        when(current){
            "Home"->home()
            "Printer"->printer()
            "Preview"->preview()
            "Queue"->queue()
            "Diagnostics"->diagnostics()
            "Settings"->settings()
        }
        refreshStatus()
    }
    private fun connectionText():String{
        val d=UsbPrinter.candidate(this)
        return if(d==null)"Not connected" else if(UsbPrinter.manager(this).hasPermission(d))"USB detected · access granted" else "USB detected · permission required"
    }
    private fun refreshStatus(){
        statusLine?.text=connectionText()
        val s=Engine.state
        jobLine?.text=s.title
        detailLine?.text=s.phase
        progress?.max=maxOf(1,s.total);progress?.progress=s.done;progress?.isIndeterminate=s.busy&&s.total==0
    }
    private fun home(){
        title("Canon Pocket","Experimental offline USB printing")
        card().apply{
            line("CANON LBP2900 / 2900B",12f,accent,true)
            statusLine=text(connectionText(),22f,ink,true);addView(statusLine)
            line("USB OTG  •  CAPT 2.1  •  600 DPI",14f)
            action("Connect printer"){go("Printer")}
        }
        card().apply{
            line("Print a document",22f,ink,true)
            line("PDF, images and plain text. Everything stays on your phone.")
            action("Select documents"){select()}
            if(docs.isNotEmpty())action("Resume document preview",false){go("Preview")}
        }
        card().apply{
            line("First-time hardware check",18f,ink,true)
            line("Printing is experimental until your physical printer confirms output.")
            action("Open test & diagnostics",false){go("Printer")}
        }
        jobCard()
    }
    private fun jobCard(){card().apply{
        line("Current job",18f,ink,true);jobLine=text(Engine.state.title,16f,ink,true);addView(jobLine)
        detailLine=text(Engine.state.phase,14f,muted);addView(detailLine,LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(8)})
        progress=ProgressBar(this@MainActivity,null,android.R.attr.progressBarStyleHorizontal);addView(progress,LinearLayout.LayoutParams(-1,dp(12)).apply{topMargin=dp(10)})
        action("Cancel active job",false){if(Engine.busy()){Engine.cancel();toast("Cancellation requested. Check physical output.")}else toast("No active job")}
    }}
    private fun printer(){
        title("Printer","Connect, identify and verify the hardware")
        card().apply{
            line("Canon LBP2900(B)",22f,ink,true);statusLine=text(connectionText(),16f,accent,true);addView(statusLine)
            line("Connect a USB-C OTG adapter and the printer's USB cable. Power on the printer separately.")
            action("Request USB access"){
                val d=UsbPrinter.candidate(this@MainActivity)
                if(d==null)toast("No supported VID/PID detected. Open diagnostics.")else if(UsbPrinter.manager(this@MainActivity).hasPermission(d))toast("USB access already granted")else UsbPrinter.request(this@MainActivity,d)
            }
            action("Identify & read status",false){
                Engine.probe(this@MainActivity){toast(it);if(current=="Diagnostics")render()}
                toast("Checking CAPT response…")
            }
            action("Print one A4 test page"){
                AlertDialog.Builder(this@MainActivity).setTitle("Print experimental test page?")
                    .setMessage("Load one A4 sheet. This sends real CAPT commands. If the printer does not complete, do not retry until you check output and diagnostics.")
                    .setNegativeButton("Cancel",null).setPositiveButton("Print"){_,_->startJob(true)}.show()
            }
        }
        card().apply{line("Connection diagnostics",18f,ink,true);line(UsbPrinter.describe(this@MainActivity),13f);action("View protocol log",false){go("Diagnostics")}}
    }
    private fun select(){startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply{type="*/*";addCategory(Intent.CATEGORY_OPENABLE);putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true);putExtra(Intent.EXTRA_MIME_TYPES,arrayOf("application/pdf","image/*","text/plain"))},10)}
    private fun importUris(uris:List<Uri>){
        toast("Importing ${uris.size} document(s)…")
        executor.execute{
            val imported=mutableListOf<LocalDocument>();var issue:String?=null
            try{require(uris.size<=10){"Select up to 10 documents"};for(uri in uris)imported+=Documents.import(this,uri)}
            catch(e:Exception){issue=e.message;imported.forEach{it.delete()};imported.clear()}
            handler.post{if(issue!=null)toast(issue!!) else{docs.forEach{it.delete()};docs.clear();docs.addAll(imported);previewPage=0;range="all";go("Preview")}}
        }
    }
    private fun preview(){
        title("Document preview","Review the first document and configure printing")
        if(docs.isEmpty()){add(button("Select documents"){select()});return}
        card().apply{
            line(docs.first().name,17f,ink,true)
            if(docs.size>1)line("+ ${docs.size-1} additional document(s)",13f)
            val image=ImageView(this@MainActivity).apply{adjustViewBounds=true;scaleType=ImageView.ScaleType.FIT_CENTER;setBackgroundColor(Color.WHITE);contentDescription="Page preview"}
            addView(image,LinearLayout.LayoutParams(-1,dp(280)))
            val label=text("Rendering preview…",13f,muted);addView(label)
            val row=horizontal()
            row.addView(button("Previous",false){if(previewPage>0){previewPage--;render()}},LinearLayout.LayoutParams(0,-2,1f))
            row.addView(button("Next",false){previewPage++;render()},LinearLayout.LayoutParams(0,-2,1f).apply{marginStart=dp(8)})
            addView(row)
            val doc=docs.first();val page=previewPage;val generation=previewGeneration;val options=opts
            executor.execute{
                try{Documents.open(doc).use{src->
                    val safe=page.coerceIn(0,src.pages-1)
                    val bitmap=Raster.preview(src,safe,options)
                    handler.post{if(generation!=previewGeneration){bitmap.recycle();return@post};previewPage=safe;previewBitmap=bitmap;image.setImageBitmap(bitmap);label.text="Page ${safe+1} of ${src.pages} • layout preview"}
                }}catch(e:Exception){handler.post{if(generation==previewGeneration)label.text="Cannot preview: ${e.message}"}}
            }
        }
        card().apply{
            line("Print settings",20f,ink,true);line("Paper: A4 · 600 DPI · monochrome")
            val copies=EditText(this@MainActivity).apply{inputType=android.text.InputType.TYPE_CLASS_NUMBER;setText(opts.copies.toString());hint="Copies";setTextColor(ink)}
            line("Copies (1–20)",13f);addView(copies)
            val pages=EditText(this@MainActivity).apply{singleLine();setText(range);hint="all, odd, even, 1-3,5";setTextColor(ink)}
            line("Pages per document",13f);addView(pages)
            val margin=EditText(this@MainActivity).apply{inputType=android.text.InputType.TYPE_CLASS_NUMBER;setText(opts.marginMm.toString());setTextColor(ink)}
            line("Margins in mm (5–40)",13f);addView(margin)
            fun check(label:String,checked:Boolean)=CheckBox(this@MainActivity).apply{text=label;isChecked=checked;setTextColor(ink);addView(this)}
            val landscape=check("Rotate 90° (landscape)",opts.landscape)
            val dither=check("Image dithering",opts.dither)
            val toner=check("Toner saving (experimental)",opts.tonerSave)
            val reverse=check("Reverse page order",opts.reverse)
            fun save():Boolean=try{opts=PrintOptions(copies.text.toString().toInt(),landscape.isChecked,margin.text.toString().toInt(),dither.isChecked,toner.isChecked,reverse.isChecked);range=pages.text.toString();true}catch(e:Exception){toast("Enter valid copies and margins");false}
            action("Update preview",false){if(save())render()}
            action("Print selected pages"){if(save())startJob(false)}
            action("Discard documents",false){docs.forEach{it.delete()};docs.clear();go("Home")}
        }
    }
    private fun EditText.singleLine(){setSingleLine(true)}
    private fun startJob(test:Boolean){
        val device=UsbPrinter.candidate(this)?:run{toast("Connect the Canon LBP2900B first");go("Printer");return}
        if(!UsbPrinter.manager(this).hasPermission(device)){UsbPrinter.request(this,device);toast("Grant access, then tap Print again");return}
        if(!test&&docs.isEmpty())return
        val spec=JobSpec(if(test)emptyList()else docs.toList(),if(test)PrintOptions(dither=true)else opts,if(test) "all" else range,test)
        if(PrintWorker.launch(this,spec)){if(!test)docs.clear();go("Queue")}else toast("A print job is active or foreground service could not start")
    }
    private fun queue(){
        title("Print jobs","Physical completion is reported separately from transmission")
        jobCard()
        card().apply{
            line("History",20f,ink,true)
            val history=Engine.history(this@MainActivity)
            if(history.isEmpty())line("No recorded print jobs") else history.forEach{line(it,14f)}
            action("Refresh history",false){render()}
            action("Clear history",false){Engine.clearHistory(this@MainActivity);render()}
        }
    }
    private fun diagnostics(){
        title("Diagnostics","Export an anonymized hardware report")
        card().apply{line("USB descriptors",18f,ink,true);line(UsbPrinter.describe(this@MainActivity),13f);action("Refresh",false){render()}}
        card().apply{line("Protocol trace",18f,ink,true);line(Engine.report().ifBlank{"No protocol activity recorded."},12f)
            action("Export report"){startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply{type="text/plain";addCategory(Intent.CATEGORY_OPENABLE);putExtra(Intent.EXTRA_TITLE,"canon-pocket-diagnostics.txt")},11)}
            action("Clear protocol trace",false){Engine.clearLog();render()}
        }
    }
    private fun settings(){
        title("Settings","Local privacy and printer integration")
        card().apply{
            line("Privacy",20f,ink,true);line("No internet, advertising or analytics permissions. Imported files live in private cache and are deleted after job completion.")
            val prefs=getSharedPreferences("settings",MODE_PRIVATE)
            addView(Switch(this@MainActivity).apply{text="Keep local job history";setTextColor(ink);isChecked=prefs.getBoolean("history",true);setOnCheckedChangeListener{_,on->prefs.edit().putBoolean("history",on).apply();if(!on)Engine.clearHistory(this@MainActivity)}})
            action("Clear temporary files",false){if(Engine.busy())toast("Wait for the print job to end")else{docs.clear();cacheDir.listFiles()?.filter{it.name.startsWith("input-")||it.name.startsWith("system-")}?.forEach{it.delete()};toast("Temporary print files cleared")}}
        }
        card().apply{
            line("Android printing",20f,ink,true);line("Enable Canon Pocket in your system printing settings; USB permission must be granted in this app first.")
            action("Open printing settings",false){runCatching{startActivity(Intent(Settings.ACTION_PRINT_SETTINGS))}.onFailure{toast("Printing settings unavailable")}}
            action("USB diagnostics",false){go("Diagnostics")}
        }
        card().apply{
            line("About Canon Pocket",20f,ink,true);line("0.1.2 · Hardware alpha")
            line("Independent GPL-3.0 project. CAPT driver adapted from Alexey Galakhov and contributors. Not affiliated with Canon. LBP2900B physical tests pending.")
            line("Office documents: export as PDF in your document editor before printing.")
        }
    }
    override fun onActivityResult(request:Int,result:Int,data:Intent?){
        super.onActivityResult(request,result,data)
        if(result!=RESULT_OK)return
        if(request==10){
            val clip=data?.clipData;val uris=if(clip!=null)(0 until clip.itemCount).map{clip.getItemAt(it).uri}else listOfNotNull(data?.data)
            if(uris.isNotEmpty())importUris(uris)
        }else if(request==11){
            val uri=data?.data?:return
            val report="Canon Pocket hardware alpha\nAndroid ${Build.VERSION.SDK_INT}\n"+UsbPrinter.describe(this)+"\n"+Engine.report()
            executor.execute{runCatching{contentResolver.openOutputStream(uri)?.use{it.write(report.toByteArray())}?:error("Cannot open report")}.onSuccess{handler.post{toast("Report exported")}}.onFailure{handler.post{toast("Export failed: ${it.message}")}}}
        }
    }
    override fun onDestroy(){handler.removeCallbacksAndMessages(null);runCatching{unregisterReceiver(receiver)};previewBitmap?.recycle();docs.forEach{it.delete()};executor.shutdownNow();super.onDestroy()}
}
