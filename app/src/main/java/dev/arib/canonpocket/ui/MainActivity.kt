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
    private var previewDocument=0
    private var duplex=false
    private var duplexFirstReverse=false
    private var duplexSecondReverse=true
    private var lastDuplexStage:ManualDuplex.Stage?=null
    private var previewBitmap:Bitmap?=null
    private var previewGeneration=0
    private lateinit var shell:LinearLayout
    private lateinit var body:LinearLayout
    private var statusLine:TextView?=null
    private var jobLine:TextView?=null
    private var detailLine:TextView?=null
    private var progress:ProgressBar?=null
    private var dark=false
    private val bg get()=if(dark)0xff11151c.toInt() else 0xfff4f6fa.toInt()
    private val surface get()=if(dark)0xff1e2631.toInt() else Color.WHITE
    private val ink get()=if(dark)0xffedf2f8.toInt() else 0xff182335.toInt()
    private val muted get()=if(dark)0xffaebdce.toInt() else 0xff526277.toInt()
    private val accent get()=if(dark)0xff99c5ff.toInt() else 0xff245bb0.toInt()
    private val stroke get()=if(dark)0xff344152.toInt() else 0xffdce3ed.toInt()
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
    private val poll=object:Runnable{override fun run(){refreshStatus();val stage=ManualDuplex.session?.stage;if(current=="Queue"&&stage!=lastDuplexStage)render();handler.postDelayed(this,800)}}
    override fun onCreate(savedInstanceState:Bundle?){
        dark=resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK==Configuration.UI_MODE_NIGHT_YES
        if(dark)setTheme(resources.getIdentifier("AppThemeDark","style",packageName))
        super.onCreate(savedInstanceState)
        Engine.recover(this)
        val filter=IntentFilter().apply{addAction(UsbPrinter.PERMISSION);addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED);addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)}
        if(Build.VERSION.SDK_INT>=33)registerReceiver(receiver,filter,Context.RECEIVER_NOT_EXPORTED)else @Suppress("DEPRECATION") registerReceiver(receiver,filter)
        if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED)requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),12)
        if(ManualDuplex.active())current="Queue";render();handleShare(intent);handler.post(poll)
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
        text=label;textSize=15f;setTypeface(null,Typeface.BOLD);gravity=Gravity.CENTER;setTextColor(if(primary){if(dark)0xff142943.toInt()else Color.WHITE}else accent);background=round(if(primary)accent else surface,12,if(primary)null else stroke)
        foreground=android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x224b77b0),null,round(Color.WHITE,12));minHeight=dp(48);setPadding(dp(12),dp(8),dp(12),dp(8));isClickable=true;isFocusable=true;setOnClickListener{action()}
        accessibilityDelegate=object:View.AccessibilityDelegate(){override fun onInitializeAccessibilityNodeInfo(host:View,info:android.view.accessibility.AccessibilityNodeInfo){super.onInitializeAccessibilityNodeInfo(host,info);info.className="android.widget.Button"}}
    }
    private fun LinearLayout.line(s:String,size:Float=15f,color:Int=muted,bold:Boolean=false){addView(text(s,size,color,bold),LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(8)})}
    private fun LinearLayout.action(s:String,primary:Boolean=true,fn:()->Unit){addView(button(s,primary,fn),LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(8)})}
    private fun title(s:String,sub:String){add(text(s,32f,ink,true),4);add(text(sub,15f,muted),16)}
    private fun go(s:String){current=s;render()}
    private fun toast(s:String){Toast.makeText(this,s,Toast.LENGTH_LONG).show()}
    private fun render(){
        lastDuplexStage=ManualDuplex.session?.stage
        previewGeneration++;renderSheet={};previewBitmap?.recycle();previewBitmap=null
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
        body=column().apply{setPadding(dp(16),dp(16),dp(16),dp(24))}
        scroll.addView(body);shell.addView(scroll,LinearLayout.LayoutParams(-1,0,1f))
        val nav=horizontal().apply{setBackgroundColor(surface);setPadding(dp(4),dp(6),dp(4),dp(6))}
        for(s in listOf("Home","Printer","Queue","Settings")){
            val label=when(s){"Home"->"Home";"Printer"->"Printer";"Queue"->"Jobs";else->"Settings"}
            val v=text(label,13f,if(current==s)accent else muted,current==s).apply{gravity=Gravity.CENTER;minHeight=dp(48);setOnClickListener{go(s)};isFocusable=true
                if(current==s)background=round(if(dark)0xff263e5b.toInt()else 0xffe0ecfc.toInt(),12)}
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
        title("Canon Pocket","USB printing, directly from your phone")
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
            if(ManualDuplex.active())action("Resume manual duplex",false){go("Queue")}
        }
        card().apply{
            line("Printer tools",18f,ink,true)
            line("Test the printer or inspect connection diagnostics.")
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
    private fun select(){if(ManualDuplex.active()){toast("Finish or cancel manual duplex first");go("Queue");return};startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply{type="*/*";addCategory(Intent.CATEGORY_OPENABLE);putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true);putExtra(Intent.EXTRA_MIME_TYPES,arrayOf("application/pdf","image/*","text/plain"))},10)}
    private fun importUris(uris:List<Uri>){
        if(ManualDuplex.active()){toast("Finish or cancel manual duplex first");go("Queue");return}
        toast("Importing ${uris.size} document(s)…")
        executor.execute{
            val imported=mutableListOf<LocalDocument>();var issue:String?=null
            try{require(uris.size<=10){"Select up to 10 documents"};for(uri in uris)imported+=Documents.import(this,uri)}
            catch(e:Exception){issue=e.message;imported.forEach{it.delete()};imported.clear()}
            handler.post{if(issue!=null)toast(issue!!) else{docs.forEach{it.delete()};docs.clear();docs.addAll(imported);previewPage=0;previewDocument=0;range="all";duplex=false;go("Preview")}}
        }
    }
    private fun preview(){
        title("Print setup","Review the sheet and select the pages to print")
        if(docs.isEmpty()){add(button("Select documents"){select()});return}
        previewDocument=previewDocument.coerceIn(0,docs.lastIndex)
        val previewCard=card()
        val documentLabel=text("",17f,ink,true)
        previewCard.addView(documentLabel)
        val picker=Spinner(this).apply{
            adapter=ArrayAdapter(this@MainActivity,android.R.layout.simple_spinner_dropdown_item,docs.map{it.name})
            setSelection(previewDocument)
        }
        if(docs.size>1)previewCard.addView(picker,LinearLayout.LayoutParams(-1,dp(48)))
        val image=ImageView(this).apply{adjustViewBounds=true;scaleType=ImageView.ScaleType.FIT_CENTER;setBackgroundColor(if(dark)0xff11151c.toInt() else 0xffe4eaf1.toInt());setPadding(dp(12),dp(12),dp(12),dp(12));contentDescription="Printed sheet preview; tap to enlarge"}
        previewCard.addView(image,LinearLayout.LayoutParams(-1,dp(390)).apply{topMargin=dp(12)})
        val label=text("Rendering preview…",13f,muted);previewCard.addView(label)
        val row=horizontal()
        var selectedPages=listOf<Int>();var pageCount=0
        val previous=button("‹ Previous",false){if(previewPage>0){previewPage--;renderSheet()}}
        val next=button("Next ›",false){if(previewPage<selectedPages.lastIndex){previewPage++;renderSheet()}}
        // Actual renderer is assigned after the controls have been created.
        row.addView(previous,LinearLayout.LayoutParams(0,-2,1f))
        row.addView(next,LinearLayout.LayoutParams(0,-2,1f).apply{marginStart=dp(8)})
        previewCard.addView(row)
        previewCard.line("Tap the sheet to enlarge • A4 · monochrome · layout approximation",12f)
        image.setOnClickListener{previewBitmap?.let{showLargePreview(it)}}
        val settings=card()
        settings.line("Print settings",21f,ink,true)
        settings.line("A4 · 600 DPI · fit to page",13f)
        fun spinner(values:List<String>,initial:Int):Spinner=Spinner(this).apply{
            adapter=ArrayAdapter(this@MainActivity,android.R.layout.simple_spinner_dropdown_item,values)
            setSelection(initial);settings.addView(this,LinearLayout.LayoutParams(-1,dp(48)))
        }
        settings.line("Pages",13f,ink,true)
        val modes=listOf("All pages","Even pages only","Odd pages only","Custom range")
        val mode=spinner(modes,when(range){"all"->0;"even"->1;"odd"->2;else->3})
        val custom=EditText(this).apply{setSingleLine(true);setTextColor(ink);setHintTextColor(muted);hint="1-3, 5, 8-10";setText(if(range in listOf("all","even","odd"))"" else range)}
        settings.addView(custom);custom.visibility=if(mode.selectedItemPosition==3)View.VISIBLE else View.GONE
        settings.line("Orientation",13f,ink,true)
        val orientation=spinner(listOf("Portrait / original","Rotate 90°"),if(opts.landscape)1 else 0)
        settings.line("Margins",13f,ink,true)
        val marginLabel=text("${opts.marginMm} mm",14f,accent,true);settings.addView(marginLabel)
        val margin=SeekBar(this).apply{max=35;progress=opts.marginMm-5;contentDescription="Page margin"}
        settings.addView(margin)
        settings.line("Copies",13f,ink,true)
        val copies=spinner((1..20).map{it.toString()},opts.copies-1)
        fun check(label:String,checked:Boolean)=CheckBox(this).apply{text=label;isChecked=checked;setTextColor(ink);settings.addView(this)}
        val dither=check("Photo / grayscale dithering",opts.dither)
        val toner=check("Toner saving (experimental)",opts.tonerSave)
        val reverse=check("Reverse page order",opts.reverse)
        val duplexCheck=check("Manual double-sided printing",duplex)
        val duplexDetails=column()
        settings.addView(duplexDetails)
        duplexDetails.line("Even pages first, then reload the stack to print the odd pages. One PDF/document and one copy at a time.",13f)
        val firstOrder=CheckBox(this).apply{text="Reverse even-page order";setTextColor(ink);isChecked=duplexFirstReverse}
        val secondOrder=CheckBox(this).apply{text="Reverse odd-page order (adjust when reloading)";setTextColor(ink);isChecked=duplexSecondReverse}
        duplexDetails.addView(firstOrder);duplexDetails.addView(secondOrder)
        val summary=text("",14f,muted);settings.addView(summary)
        val printButton=button("Print selected pages"){if(duplex)startDuplex(pageCount)else startJob(false)}
        settings.addView(printButton,LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(12)})
        settings.action("Discard documents",false){docs.forEach{it.delete()};docs.clear();go("Home")}
        fun enabled(v:View,on:Boolean){v.isEnabled=on;v.alpha=if(on)1f else .45f}
        fun update(reset:Boolean=false){
            if(current!="Preview")return
            duplex=duplexCheck.isChecked
            custom.visibility=if(mode.selectedItemPosition==3&&!duplex)View.VISIBLE else View.GONE
            duplexDetails.visibility=if(duplex)View.VISIBLE else View.GONE
            enabled(mode,!duplex);enabled(copies,!duplex);enabled(reverse,!duplex)
            marginLabel.text="${margin.progress+5} mm"
            opts=PrintOptions(if(duplex)1 else copies.selectedItemPosition+1,orientation.selectedItemPosition==1,margin.progress+5,dither.isChecked,toner.isChecked,!duplex&&reverse.isChecked)
            range=if(duplex)"all" else when(mode.selectedItemPosition){0->"all";1->"even";2->"odd";else->custom.text.toString()}
            duplexFirstReverse=firstOrder.isChecked;duplexSecondReverse=secondOrder.isChecked
            if(reset)previewPage=0
            documentLabel.text=docs[previewDocument].name
            val generation=++previewGeneration
            val allDocs=docs.toList();val doc=allDocs[previewDocument];val options=opts;val expression=range;val index=previewPage;val manual=duplex
            label.text="Rendering sheet…";enabled(printButton,false);image.isClickable=false
            val callback=Runnable{
                if(generation!=previewGeneration)return@Runnable
                executor.execute{
                    try{
                        if(manual)require(allDocs.size==1){"Manual duplex supports one document at a time"}
                        require(expression.isNotBlank()){"Enter a custom page range"}
                        Documents.open(doc).use{src->
                            val selection=pageSelection(expression,src.pages,options.reverse)
                            if(manual)duplexPlan(src.pages)
                            val safe=index.coerceIn(0,selection.lastIndex)
                            val bmp=Raster.preview(src,selection[safe],options)
                            val count=src.pages
                            // Validate the range for every document before enabling Print.
                            val total=try{allDocs.sumOf{d->if(d==doc)selection.size else Documents.open(d).use{pageSelection(expression,it.pages,options.reverse).size}}*options.copies}catch(t:Throwable){bmp.recycle();throw t}
                            if(total !in 1..1000){bmp.recycle();error("Job must contain 1–1000 pages")}
                            handler.post{
                                if(generation!=previewGeneration){bmp.recycle();return@post}
                                previewPage=safe;selectedPages=selection;pageCount=count
                                image.setImageBitmap(bmp);previewBitmap?.recycle();previewBitmap=bmp;image.isClickable=true
                                label.text="Page ${selection[safe]+1} of $count  ·  Selected ${safe+1} / ${selection.size}"
                                enabled(previous,safe>0);enabled(next,safe<selection.lastIndex)
                                summary.text=if(manual)"${(count+1)/2} sheets · ${count/2} even sides first · final odd side on fresh paper if needed" else "$total printed page(s) · $total sheet(s)"
                                printButton.text=if(manual)"Start manual duplex" else "Print $total page(s)"
                                enabled(printButton,true)
                            }
                        }
                    }catch(e:Exception){handler.post{if(generation==previewGeneration){label.text=e.message?:"Preview unavailable";summary.text="Check the document and settings";enabled(previous,false);enabled(next,false);image.setImageDrawable(null);previewBitmap?.recycle();previewBitmap=null}}}
                }
            }
            handler.postDelayed(callback,180)
        }
        renderSheet={update()}
        fun changed(sp:Spinner,fn:()->Unit){sp.onItemSelectedListener=object:AdapterView.OnItemSelectedListener{
            override fun onItemSelected(parent:AdapterView<*>?,view:View?,position:Int,id:Long){fn()}
            override fun onNothingSelected(parent:AdapterView<*>?){}
        }}
        changed(picker){previewDocument=picker.selectedItemPosition;update(true)}
        listOf(mode,orientation,copies).forEach{changed(it){update(true)}}
        listOf(dither,toner,reverse,duplexCheck,firstOrder,secondOrder).forEach{it.setOnCheckedChangeListener{_,_->update(true)}}
        custom.addTextChangedListener(object:android.text.TextWatcher{
            override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){}
            override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){update(true)}
            override fun afterTextChanged(s:android.text.Editable?){}
        })
        margin.setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener{
            override fun onProgressChanged(bar:SeekBar?,value:Int,fromUser:Boolean){if(fromUser)update()}
            override fun onStartTrackingTouch(bar:SeekBar?){}
            override fun onStopTrackingTouch(bar:SeekBar?){}
        })
        update()
    }
    private var renderSheet:()->Unit={}
    private fun showLargePreview(bitmap:Bitmap){
        val copy=bitmap.copy(Bitmap.Config.ARGB_8888,false)
        val zoom=ImageView(this).apply{setImageBitmap(copy);adjustViewBounds=true;scaleType=ImageView.ScaleType.FIT_CENTER;setBackgroundColor(0xff333b46.toInt());contentDescription="Enlarged print preview"}
        val dialog=Dialog(this);dialog.setContentView(zoom);dialog.window?.setLayout(-1,-1)
        var factor=1f;var lastX=0f;var lastY=0f
        val detector=ScaleGestureDetector(this,object:ScaleGestureDetector.SimpleOnScaleGestureListener(){
            override fun onScale(d:ScaleGestureDetector):Boolean{factor=(factor*d.scaleFactor).coerceIn(1f,4f);zoom.scaleX=factor;zoom.scaleY=factor;if(factor==1f){zoom.translationX=0f;zoom.translationY=0f};return true}
        })
        zoom.setOnTouchListener{_,event->
            detector.onTouchEvent(event)
            if(event.actionMasked==MotionEvent.ACTION_DOWN||event.actionMasked==MotionEvent.ACTION_POINTER_UP){lastX=event.rawX;lastY=event.rawY}
            if(event.actionMasked==MotionEvent.ACTION_MOVE&&!detector.isInProgress&&event.pointerCount==1&&factor>1f){
                val bx=zoom.width*(factor-1)/2;val by=zoom.height*(factor-1)/2
                zoom.translationX=(zoom.translationX+event.rawX-lastX).coerceIn(-bx,bx)
                zoom.translationY=(zoom.translationY+event.rawY-lastY).coerceIn(-by,by)
                lastX=event.rawX;lastY=event.rawY
            }
            true
        }
        dialog.setOnDismissListener{zoom.setImageDrawable(null);copy.recycle()};dialog.show();dialog.window?.setLayout(-1,-1)
    }
    private fun startDuplex(count:Int){
        if(ManualDuplex.active()||Engine.busy()){toast("Finish the active job first");return}
        if(docs.size!=1||count<2){toast("Select one document with at least two pages");return}
        AlertDialog.Builder(this).setTitle("Manual double-sided printing")
            .setMessage("Print the even pages first. The app will wait until you reload the stack before printing odd pages. Test with two sheets first to confirm the feed direction and order.")
            .setNegativeButton("Cancel",null).setPositiveButton("Continue"){_,_->
                ManualDuplex.begin(docs.single(),opts,count,duplexFirstReverse,duplexSecondReverse)
                docs.clear();go("Queue")
            }.show()
    }
    private fun EditText.singleLine(){setSingleLine(true)}
    private fun startJob(test:Boolean){
        val device=UsbPrinter.candidate(this)?:run{toast("Connect the Canon LBP2900B first");go("Printer");return}
        if(!UsbPrinter.manager(this).hasPermission(device)){UsbPrinter.request(this,device);toast("Grant access, then tap Print again");return}
        if(ManualDuplex.active()){toast("Finish or cancel manual duplex first");go("Queue");return}
        if(!test&&docs.isEmpty())return
        val spec=JobSpec(if(test)emptyList()else docs.toList(),if(test)PrintOptions(dither=true)else opts,if(test) "all" else range,test)
        if(PrintWorker.launch(this,spec)){if(!test)docs.clear();go("Queue")}else toast("A print job is active or foreground service could not start")
    }
    private fun queue(){
        title("Print jobs","Track progress and completed jobs")
        duplexCard()
        jobCard()
        card().apply{
            line("History",20f,ink,true)
            val history=Engine.history(this@MainActivity)
            if(history.isEmpty())line("No recorded print jobs") else history.forEach{line(it,14f)}
            action("Refresh history",false){render()}
            action("Clear history",false){Engine.clearHistory(this@MainActivity);render()}
        }
    }
    private fun duplexCard(){
        val session=ManualDuplex.session?:return
        val stage=session.stage
        card().apply{
            line("Manual duplex",21f,ink,true);line(session.doc.name,14f)
            when(stage){
                ManualDuplex.Stage.EVEN -> {line("Step 1 · Print even pages",17f,accent,true);line("Load ${session.plan.even.size} blank sheets. Pages: ${session.plan.first(session.firstReverse).joinToString(", ")}");action("Print even pages"){launchDuplex()}}
                ManualDuplex.Stage.RELOAD -> {
                    line("Step 2 · Reload printed sheets",17f,accent,true)
                    line("Return only the printed stack to the input tray with the blank side in the printer's feed orientation. Check the top edge and stack order using your two-sheet test; do not add blank sheets.")
                    val order=CheckBox(this@MainActivity).apply{text="Reverse odd-page order";setTextColor(ink);isChecked=session.secondReverse;setOnCheckedChangeListener{_,on->ManualDuplex.setSecondReverse(on)}}
                    addView(order)
                    action("I have reloaded · Print odd pages"){AlertDialog.Builder(this@MainActivity).setTitle("Confirm stack is reloaded").setMessage("Check the blank side and orientation before printing. The app cannot detect the paper's side or order.").setNegativeButton("Not yet",null).setPositiveButton("Print"){_,_->launchDuplex()}.show()}
                }
                ManualDuplex.Stage.FRESH -> {line("Step 3 · Final single-sided page",17f,accent,true);line("Remove the finished stack and insert one fresh sheet for page ${session.plan.finalOdd.single()}.");action("Print final page"){launchDuplex()}}
                ManualDuplex.Stage.DONE -> {line("Manual duplex completed",17f,accent,true);line("Printer reported completion for all passes. Check the finished sheets.")}
                ManualDuplex.Stage.FAILED -> {line("Manual duplex stopped",17f,ink,true);line(session.note);line("Check actual output. The app will not automatically retry or resume this stack.")}
                else -> line("Printing this pass… Wait for confirmed printer completion.",16f,accent,true)
            }
            if(stage in listOf(ManualDuplex.Stage.EVEN,ManualDuplex.Stage.RELOAD,ManualDuplex.Stage.FRESH,ManualDuplex.Stage.DONE,ManualDuplex.Stage.FAILED)){
                action(if(ManualDuplex.active())"End duplex session" else "Dismiss",false){
                    if(ManualDuplex.active())AlertDialog.Builder(this@MainActivity).setTitle("End manual duplex?").setMessage("The remaining pages will not be printed.").setNegativeButton("Keep",null).setPositiveButton("End"){_,_->ManualDuplex.discard();render()}.show()
                    else{ManualDuplex.discard();render()}
                }
            }
        }
    }
    private fun launchDuplex(){
        val device=UsbPrinter.candidate(this)?:run{toast("Connect the printer via USB");return}
        if(!UsbPrinter.manager(this).hasPermission(device)){UsbPrinter.request(this,device);toast("Grant access, then tap Print again");return}
        if(ManualDuplex.start(this))render()else toast("Printer is busy or the pass could not start")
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
            action("Clear temporary files",false){if(Engine.busy()||ManualDuplex.active())toast("Finish the print or duplex session first")else{docs.clear();cacheDir.listFiles()?.filter{it.name.startsWith("input-")||it.name.startsWith("system-")}?.forEach{it.delete()};toast("Temporary print files cleared")}}
        }
        card().apply{
            line("Android printing",20f,ink,true);line("Enable Canon Pocket in your system printing settings; USB permission must be granted in this app first.")
            action("Open printing settings",false){runCatching{startActivity(Intent(Settings.ACTION_PRINT_SETTINGS))}.onFailure{toast("Printing settings unavailable")}}
            action("USB diagnostics",false){go("Diagnostics")}
        }
        card().apply{
            line("About Canon Pocket",20f,ink,true);line("0.2.0 · Preview and duplex beta")
            line("Independent GPL-3.0 project. CAPT driver adapted from Alexey Galakhov and contributors. Not affiliated with Canon. LBP2900B printing confirmed by the project owner on v0.1.2. New duplex flow requires testing.")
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
