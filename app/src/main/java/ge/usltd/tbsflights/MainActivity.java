package ge.usltd.tbsflights;

import android.app.*;
import static ge.usltd.tbsflights.Ui.tr;
import android.os.*;
import android.content.*;
import android.content.res.Configuration;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.util.TypedValue;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.util.*;
import java.util.concurrent.*;

public final class MainActivity extends Activity {
    private final ExecutorService coordinator=Executors.newSingleThreadExecutor(), network=Executors.newFixedThreadPool(2);
    private final Handler handler=new Handler(Looper.getMainLooper());
    private Updates updates;
    private int startMin,endMin;
    private AirlineLogos logos;
    private SharedPreferences prefs,cache;
    private boolean next,showAll,summary,auto=true,active,busy,dark;
    private int direction=0; private volatile int generation=0; private String airline="",route="",flight="";
    private int bg,fg,muted,accent,headerBg,dividerColor,arrivalColor,departureColor;
    private TextView window,sync,listTitle; private CountRow stats,arrStats,depStats; private TextView[] totals; private ImageButton refresh,filter; private ProgressBar progress;private ListView list;private FlightAdapter adapter;private Snapshot snapshot; private String error="";
    private final Runnable tick=new Runnable(){public void run(){if(!active)return;FlightLogic.Window w=FlightLogic.window(System.currentTimeMillis(),next,startMin,endMin);if(!busy&&((snapshot!=null&&!w.key().equals(snapshot.key))||(auto&&(snapshot==null||System.currentTimeMillis()-snapshot.fetched>=120000))))refresh();else render();handler.postDelayed(this,30000);}};
    @Override public void onCreate(Bundle state){
        dark=(getResources().getConfiguration().uiMode&Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES;setTheme(dark?android.R.style.Theme_Material_NoActionBar:android.R.style.Theme_Material_Light_NoActionBar);super.onCreate(state);
        bg=dark?0xff101820:Color.WHITE;fg=dark?0xffe6edf5:0xff182633;muted=dark?0xffa4b4c5:0xff536575;accent=dark?0xff172c40:0xff183c5b;
        headerBg=dark?0xff18232e:0xfff0f5fa;dividerColor=dark?0xff2a3948:0xffdbe5ed;arrivalColor=dark?0xff8ec5ee:0xff226a99;departureColor=dark?0xff91d0ad:0xff287648;
        getWindow().setStatusBarColor(accent);getWindow().setNavigationBarColor(bg);getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        prefs=getSharedPreferences("settings",MODE_PRIVATE);cache=getSharedPreferences("native_range_v4",MODE_PRIVATE);
        Ui.ka=prefs.getBoolean("ka","ka".equals(Locale.getDefault().getLanguage()));
        startMin=prefs.getInt("startMin",590);
        endMin=prefs.getInt("endMin",660);
        next=prefs.getBoolean("next",false);direction=prefs.getInt("direction",0);showAll=prefs.getBoolean("all",false);summary=prefs.getBoolean("summary",false);auto=prefs.getBoolean("auto",true);airline=prefs.getString("airline","");route=prefs.getString("route","");flight=prefs.getString("flight","");
        logos=new AirlineLogos(getCacheDir());
        buildUi();render();refresh();
    }
    private int dp(float v){return Math.round(v*getResources().getDisplayMetrics().density);}
    private TextView text(String s,int size,int color,boolean bold){TextView t=new TextView(this);t.setText(tr(s));t.setTextSize(size*Math.max(.9f,Math.min(1.1f,getResources().getConfiguration().screenWidthDp/380f)));t.setTextColor(color);t.setIncludeFontPadding(false);if(bold)t.setTypeface(null,Typeface.BOLD);return t;}
    private LinearLayout col(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
    private LinearLayout row(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.HORIZONTAL);l.setGravity(Gravity.CENTER_VERTICAL);return l;}
    private void pad(View v,int n){v.setPadding(dp(n),dp(n),dp(n),dp(n));}
    private void add(LinearLayout p,View v){p.addView(v,new LinearLayout.LayoutParams(-1,-2));}
    private void weighted(LinearLayout p,View v){p.addView(v,new LinearLayout.LayoutParams(0,-2,1));}
    // The Termux pipeline does not generate R.java; resolve our bundled vectors by name.
    private Drawable icon(String name,int color,int size){
        int id=getResources().getIdentifier("ic_"+name,"drawable",getPackageName());
        Drawable d=getDrawable(id).mutate();d.setTint(color);d.setBounds(0,0,dp(size),dp(size));return d;
    }
    private void leading(TextView v,String name,int color,int size){
        v.setCompoundDrawablesRelative(icon(name,color,size),null,null,null);v.setCompoundDrawablePadding(dp(5));
    }
    private ImageButton action(String name,String description){
        ImageButton b=new ImageButton(this);b.setImageDrawable(icon(name,Color.WHITE,24));b.setScaleType(ImageView.ScaleType.CENTER);b.setPadding(0,0,0,0);
        TypedValue value=new TypedValue();if(getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless,value,true)&&value.resourceId!=0)b.setBackgroundResource(value.resourceId);
        b.setContentDescription(tr(description));if(Build.VERSION.SDK_INT>=26)b.setTooltipText(tr(description));
        else b.setOnLongClickListener(v->{Toast.makeText(this,b.getContentDescription(),Toast.LENGTH_SHORT).show();return true;});
        return b;
    }
    private static int mix(int a,int b,float f){return Color.rgb(Math.round(Color.red(a)*(1-f)+Color.red(b)*f),Math.round(Color.green(a)*(1-f)+Color.green(b)*f),Math.round(Color.blue(a)*(1-f)+Color.blue(b)*f));}
    private int readable(int c){return mix(c,dark?Color.WHITE:Color.BLACK,dark?0.34f:0.38f);}
    private GradientDrawable shape(int fill,int stroke,int radius){GradientDrawable d=new GradientDrawable();d.setColor(fill);d.setCornerRadius(dp(radius));if(stroke!=0)d.setStroke(dp(1),stroke);return d;}
    private void styleBadge(TextView t,String glyph,int color){
        t.setTextColor(readable(color));t.setBackground(shape(mix(headerBg,color,dark?0.16f:0.10f),mix(headerBg,color,0.38f),4));
        t.setPadding(dp(5),dp(3),dp(5),dp(3));t.setMinHeight(dp(20));t.setGravity(Gravity.CENTER);
        t.setCompoundDrawablesRelative(glyph==null?null:icon(glyph,color,13),null,null,null);t.setCompoundDrawablePadding(dp(3));
    }
    private TextView badge(String value,String glyph,int color,int size){TextView t=text(value,size,color,true);styleBadge(t,glyph,color);return t;}
    private void cell(LinearLayout parent,View view,float weight){LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,weight);if(parent.getChildCount()>0)lp.leftMargin=dp(3);parent.addView(view,lp);}
    private RadioGroup segments(String[] labels,String[] icons,int base,int selected){
        RadioGroup g=new RadioGroup(this);g.setOrientation(RadioGroup.HORIZONTAL);g.setPadding(0,dp(3),0,dp(3));
        for(int i=0;i<labels.length;i++){
            RadioButton b=new RadioButton(this);b.setId(base+i);b.setText(tr(labels[i]));b.setTextSize(12);b.setTypeface(null,Typeface.BOLD);b.setIncludeFontPadding(false);b.setGravity(Gravity.CENTER);b.setButtonDrawable((Drawable)null);b.setMinHeight(0);b.setMinimumHeight(0);b.setMinWidth(0);b.setMinimumWidth(0);b.setPadding(dp(5),dp(5),dp(5),dp(5));b.setMinHeight(dp(36));b.setSingleLine(false);b.setEllipsize(null);
            StateListDrawable states=new StateListDrawable();states.addState(new int[]{android.R.attr.state_checked},shape(accent,0,5));states.addState(new int[]{},shape(bg,dividerColor,5));
            b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x337f9fbd),states,shape(Color.WHITE,0,5)));
            ColorStateList colors=new ColorStateList(new int[][]{new int[]{android.R.attr.state_checked},new int[]{}},new int[]{Color.WHITE,fg});b.setTextColor(colors);
            if(icons!=null&&icons[i]!=null){Drawable d=icon(icons[i],fg,15);d.setTintList(colors);b.setCompoundDrawablesRelative(d,null,null,null);b.setCompoundDrawablePadding(dp(3));}
            RadioGroup.LayoutParams lp=new RadioGroup.LayoutParams(0,-2,1);if(i>0)lp.leftMargin=dp(4);g.addView(b,lp);
        }g.check(base+selected);return g;
    }
    private final class CountRow extends LinearLayout{
        final TextView label,counterOpen,boarding,lastCall;final String name;
        CountRow(String name,String glyph,int color,boolean large){super(MainActivity.this);this.name=tr(name);setOrientation(HORIZONTAL);setGravity(Gravity.CENTER_VERTICAL);setPadding(0,dp(2),0,dp(2));
            label=text(this.name+" —",large?14:13,color,true);if(glyph!=null)leading(label,glyph,color,16);addView(label,new LinearLayout.LayoutParams(0,-2,2.1f));
            counterOpen=badge("—","counter",0xff6f58e7,12);boarding=badge("—","boarding",0xffff0000,12);lastCall=badge("—","last_call",0xffff0000,12);
            if(large){
                for(String heading:new String[]{"Counter","Boarding","Last call"}){
                    TextView title=text(heading,10,muted,true);
                    title.setGravity(Gravity.CENTER);
                    cell(this,title,1);
                }
            }else{
                cell(this,counterOpen,1);cell(this,boarding,1);cell(this,lastCall,1);
            }
            show(null);
        }
        void show(FlightLogic.Counts c){label.setText(name+" "+(c==null?"—":c.remaining));
            if(counterOpen.getParent()==null)return;
            TextView[] views={counterOpen,boarding,lastCall};String[] names={"Counter open","Boarding","Last call"};int[] values=c==null?new int[]{0,0,0}:new int[]{c.counterOpen,c.boarding,c.lastCall};
            label.setContentDescription(name+" remaining "+(c==null?"unavailable":c.remaining));for(int i=0;i<views.length;i++){views[i].setText(c==null?"—":"+"+values[i]);views[i].setContentDescription(name+" "+tr(names[i])+" "+(c==null?"unavailable":values[i]));}
        }
    }
    private String statusIcon(FlightLogic.Status s){
        switch(s.state){case COUNTER_OPEN:return "counter";case BOARDING:return "boarding";case LAST_CALL:return "last_call";case GATE_CLOSED:return "gate_closed";case COMPLETED:return "check";case CANCELLED:return "cancel";case DIVERTED:return "divert";default:break;}
        if("Delayed".equals(s.phase))return "clock";
        if(s.remark.trim().isEmpty())return s.overdue?"warning":"clock";switch(s.remark.trim().toUpperCase(Locale.ROOT)){case "ON TIME":case "DELAYED":return "clock";case "COUNTER OPEN":return "counter";case "GO TO GATE":return "go_gate";default:return "info";}
    }
    private CheckBox check(String s,boolean checked){CheckBox c=new CheckBox(this);c.setText(tr(s));c.setTextColor(fg);c.setChecked(checked);return c;}
    private void buildUi(){
        LinearLayout root=col();root.setBackgroundColor(bg);
        LinearLayout top=row();top.setPadding(dp(12),0,dp(2),0);top.setBackgroundColor(accent);top.setMinimumHeight(dp(48));
        TextView title=text("TBS Flights",18,Color.WHITE,true);leading(title,"plane",Color.WHITE,23);weighted(top,title);
        ImageButton update=action("update","App updates");
        top.addView(update,new LinearLayout.LayoutParams(dp(48),dp(48)));
        updates=new Updates(this,update);
        refresh=action("refresh","Refresh flights");top.addView(refresh,new LinearLayout.LayoutParams(dp(48),dp(48)));refresh.setOnClickListener(v->refresh());
        filter=action("settings",tr("Options"));top.addView(filter,new LinearLayout.LayoutParams(dp(48),dp(48)));filter.setOnClickListener(v->filters());add(root,top);
        progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);progress.setIndeterminate(true);root.addView(progress,new LinearLayout.LayoutParams(-1,dp(2)));progress.setVisibility(View.INVISIBLE);
        LinearLayout header=col();header.setBackgroundColor(headerBg);header.setPadding(dp(8),dp(2),dp(8),dp(3));
        RadioGroup periods=segments(new String[]{"Current shift","Next shift"},new String[]{"calendar","calendar"},1001,next?1:0);periods.setOnCheckedChangeListener((g,id)->{next=id==1002;saveSettings();refresh();});add(header,periods);
        LinearLayout dates=row();window=text("",12,muted,true);leading(window,"calendar",muted,13);weighted(dates,window);sync=badge("—","refresh",muted,10);dates.addView(sync);sync.setOnClickListener(v->{if(!error.isEmpty())new AlertDialog.Builder(this).setTitle(tr("Sync error")).setMessage(error).setPositiveButton(tr("OK"),null).show();});add(header,dates);
        stats=new CountRow("Remaining",null,fg,true);arrStats=new CountRow("ARR","arrive",arrivalColor,false);depStats=new CountRow("DEP","depart",departureColor,false);add(header,stats);add(header,arrStats);add(header,depStats);
        LinearLayout metrics=row();metrics.setPadding(0,dp(3),0,dp(2));totals=new TextView[]{badge("— total","list",muted,11),badge("— done","check",departureColor,11),badge("— cancel","cancel",0xffd84a4a,11),badge("— divert","divert",0xffb07830,11)};for(TextView t:totals)cell(metrics,t,1);add(header,metrics);
        RadioGroup dirs=segments(new String[]{"Both","ARR","DEP"},new String[]{"plane","arrive","depart"},1010,direction);dirs.setOnCheckedChangeListener((g,id)->{direction=id-1010;saveSettings();render();});add(header,dirs);
        listTitle=text("",11,muted,true);leading(listTitle,"list",muted,13);listTitle.setPadding(0,dp(1),0,dp(2));add(header,listTitle);
        list=new ListView(this);list.setCacheColorHint(Color.TRANSPARENT);list.setDivider(new android.graphics.drawable.ColorDrawable(dividerColor));list.setDividerHeight(dp(1));list.addHeaderView(header,null,false);adapter=new FlightAdapter();list.setAdapter(adapter);root.addView(list,new LinearLayout.LayoutParams(-1,0,1));setContentView(root);
        list.setOnItemClickListener((parent,view,pos,id)->{Object obj=parent.getItemAtPosition(pos);if(obj instanceof Flight)details((Flight)obj);});
    }
    private static void colored(SpannableStringBuilder s,String value,int color){int start=s.length();s.append(value);s.setSpan(new ForegroundColorSpan(color),start,s.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);}
    private void saveSettings(){prefs.edit().putBoolean("next",next).putInt("direction",direction).putBoolean("all",showAll).putBoolean("summary",summary).putBoolean("auto",auto).putString("airline",airline).putString("route",route).putString("flight",flight).apply();}
    private Button clockPicker(String caption,int[] minutes,int index){
        Button b=new Button(this);
        b.setAllCaps(false);
        Runnable draw=()->b.setText(tr(caption)+"  "+String.format(Locale.US,"%02d:%02d",minutes[index]/60,minutes[index]%60));
        draw.run();
        b.setOnClickListener(v->new TimePickerDialog(this,(view,h,m)->{
            minutes[index]=h*60+m;
            draw.run();
        },minutes[index]/60,minutes[index]%60,true).show());
        return b;
    }
    private void filters(){
        LinearLayout form=col();pad(form,12);CheckBox aAll=check("Show completed / cancelled / diverted",showAll),aSummary=check(tr("Summary only"),summary),aAuto=check("Auto refresh",auto);add(form,aAll);add(form,aSummary);add(form,aAuto);
        CheckBox language=check("ქართული",Ui.ka);
        add(form,language);
        int[] minutes={startMin,endMin};
        add(form,text("Tbilisi time",13,muted,true));
        add(form,clockPicker("Start",minutes,0));
        add(form,clockPicker("End tomorrow",minutes,1));
        EditText a=new EditText(this),r=new EditText(this),f=new EditText(this);a.setHint(tr("Airline name or code"));r.setHint(tr("Route or city"));f.setHint(tr("Flight number"));a.setText(airline);r.setText(route);f.setText(flight);add(form,a);add(form,r);add(form,f);ScrollView scroll=new ScrollView(this);scroll.addView(form);
        new AlertDialog.Builder(this).setTitle(tr("Options")).setIcon(icon("settings",muted,24)).setView(scroll).setPositiveButton(tr("Apply"),(d,w)->{showAll=aAll.isChecked();summary=aSummary.isChecked();auto=aAuto.isChecked();airline=a.getText().toString().trim();route=r.getText().toString().trim();flight=f.getText().toString().trim();saveSettings();
            startMin=minutes[0];endMin=minutes[1];
            prefs.edit().putInt("startMin",startMin).putInt("endMin",endMin).putBoolean("ka",language.isChecked()).apply();
            if(language.isChecked()!=Ui.ka)recreate();else refresh();
        }).setNeutralButton(tr("Clear filters"),(d,w)->{airline=route=flight="";showAll=aAll.isChecked();summary=aSummary.isChecked();auto=aAuto.isChecked();saveSettings();render();}).setNegativeButton(tr("Cancel"),null).show();
    }
    private static String time(Long t){return t==null?"—":FlightLogic.fmt(t,"dd/MM HH:mm");}
    private LinearLayout airport(String code,String city,boolean right){
        LinearLayout side=col();
        int gravity=right?Gravity.END:Gravity.START;
        TextView id=text(code.isEmpty()?"—":code,27,Color.WHITE,true);
        id.setGravity(gravity);
        if(Build.VERSION.SDK_INT>=26)id.setAutoSizeTextTypeUniformWithConfiguration(14,27,1,TypedValue.COMPLEX_UNIT_SP);
        
        add(side,id);
        TextView label=text(city,13,0xffcce2f1,false);
        label.setGravity(gravity);
        add(side,label);
        return side;
    }
    private LinearLayout detailTime(String label,long value,long scheduled){
        LinearLayout block=col();
        add(block,text(label,12,muted,false));
        TextView clock=text(FlightLogic.fmt(value,"HH:mm"),24,fg,true);
        if(Build.VERSION.SDK_INT>=26)clock.setAutoSizeTextTypeUniformWithConfiguration(14,24,1,TypedValue.COMPLEX_UNIT_SP);
        
        add(block,clock);
        if(!FlightLogic.fmt(value,"yyyyMMdd").equals(FlightLogic.fmt(scheduled,"yyyyMMdd")))
            add(block,text(FlightLogic.fmt(value,"dd/MM"),12,muted,true));
        return block;
    }
    private void detailField(LinearLayout body,String label,String value,String glyph){
        if(value.trim().isEmpty())return;
        LinearLayout field=row();
        field.setPadding(0,dp(7),0,dp(7));
        TextView key=text(label,14,muted,false);
        leading(key,glyph,muted,17);
        weighted(field,key);
        TextView data=text(value,16,fg,true);
        data.setGravity(Gravity.END);
        weighted(field,data);
        add(body,field);
    }
    private void details(Flight f){
        FlightLogic.Status s=f.status(System.currentTimeMillis());
        LinearLayout panel=col();
        panel.setBackgroundColor(bg);
        LinearLayout header=col();
        header.setBackgroundColor(accent);
        pad(header,16);
        LinearLayout head=row();
        ImageView flag=new ImageView(this);
        flag.setScaleType(ImageView.ScaleType.FIT_CENTER);
        flag.setContentDescription("Expand "+f.airline+" logo");
        flag.setImageDrawable(icon(f.arrival?"arrive":"depart",f.arrival?arrivalColor:departureColor,24));
        flag.setOnClickListener(v->{
            ImageView full=new ImageView(this);
            full.setScaleType(ImageView.ScaleType.FIT_CENTER);
            full.setImageDrawable(flag.getDrawable().getConstantState().newDrawable(getResources()));
            full.setContentDescription(f.airline);
            full.setAdjustViewBounds(true);
            full.setMaxHeight((int)(getResources().getDisplayMetrics().heightPixels*0.65));
            AlertDialog expanded=new AlertDialog.Builder(this).setTitle(f.airline).setView(full)
                .setPositiveButton(tr("Close"),null).show();
            full.setOnClickListener(t->expanded.dismiss());
        });
        flag.setEnabled(false);
        logos.bindDetail(flag,f.logo);
        flag.setBackground(shape(Color.WHITE,0,8));
        pad(flag,4);
        head.addView(flag,new LinearLayout.LayoutParams(dp(64),dp(64)));
        LinearLayout summary=col();
        summary.setPadding(dp(12),0,0,0);
        add(summary,text(f.number,21,Color.WHITE,true));
        if(!f.airline.isEmpty())add(summary,text(f.airline,13,0xffcce2f1,false));
        weighted(head,summary);
        ImageButton close=action("close","Close flight details");
        head.addView(close,new LinearLayout.LayoutParams(dp(44),dp(44)));
        add(header,head);

        LinearLayout route=row();
        route.setGravity(Gravity.TOP);
        route.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        route.setPadding(0,dp(14),0,0);
        weighted(route,airport(f.arrival?f.route:"TBS",f.arrival?f.city:"Tbilisi",false));
        LinearLayout path=row();
        for(int i=0;i<2;i++){
            View line=new View(this);
            line.setBackgroundColor(0xff9ebccc);
            path.addView(line,new LinearLayout.LayoutParams(0,dp(1),1));
            if(i==0){
                ImageView plane=new ImageView(this);
                plane.setImageDrawable(icon("plane",Color.WHITE,20));
                plane.setRotation(90);
                path.addView(plane,new LinearLayout.LayoutParams(dp(26),dp(22)));
            }
        }
        route.addView(path,new LinearLayout.LayoutParams(dp(62),dp(32)));
        weighted(route,airport(f.arrival?"TBS":f.route,f.arrival?"Tbilisi":f.city,true));
        add(header,route);
        add(panel,header);

        LinearLayout body=col();
        body.setPadding(dp(16),dp(14),dp(16),dp(8));
        boolean narrow=getResources().getConfiguration().screenWidthDp<350||
            getResources().getConfiguration().fontScale>1.2f;
        LinearLayout info=narrow?col():row();
        TextView date=text(FlightLogic.fmt(f.scheduled,"dd/MM")+(f.arrival?" · "+tr("Arrival"):" · "+tr("Departure")),13,muted,true);
        leading(date,f.arrival?"arrive":"depart",f.arrival?arrivalColor:departureColor,15);
        date.setPadding(0,dp(4),dp(4),dp(4));
        if(narrow)add(info,date);else weighted(info,date);
        TextView status=badge(s.displayLabel(),statusIcon(s),s.color,12);
        status.setMaxLines(Integer.MAX_VALUE);
        status.setEllipsize(null);
        if(!narrow)status.setMaxWidth(dp(146));
        info.addView(status,new LinearLayout.LayoutParams(-2,-2));
        add(body,info);
        LinearLayout times=row();
        times.setGravity(Gravity.TOP);
        times.setPadding(0,dp(14),0,dp(12));
        weighted(times,detailTime("Scheduled",f.scheduled,f.scheduled));
        if(f.estimated!=null||f.actual!=null){
            View divider=new View(this);
            divider.setBackgroundColor(dividerColor);
            times.addView(divider,new LinearLayout.LayoutParams(dp(1),dp(46)));
            boolean actual=f.actual!=null;
            LinearLayout other=detailTime(actual?"Actual":"Estimated",actual?f.actual:f.estimated,f.scheduled);
            other.setPadding(dp(12),0,0,0);
            weighted(times,other);
        }
        add(body,times);
        View line=new View(this);
        line.setBackgroundColor(dividerColor);
        body.addView(line,new LinearLayout.LayoutParams(-1,dp(1)));
        if(f.actual!=null&&f.estimated!=null&&!f.estimated.equals(f.actual))
            detailField(body,"Estimated",time(f.estimated),"clock");
        LinearLayout bottom=row();
        bottom.setPadding(0,dp(8),0,0);
        if(!f.gate.isEmpty()){
            TextView gate=text(tr("Gate")+" "+f.gate,19,fg,true);
            leading(gate,"gate",departureColor,22);
            weighted(bottom,gate);
        }
        Long reference=f.actual!=null?f.actual:f.estimated;
        if(reference!=null){
            long minutes=(reference-f.scheduled)/FlightLogic.MINUTE;
            if(minutes!=0)bottom.addView(badge((minutes>0?"+":"")+minutes+" "+tr("min"),"clock",
                minutes>0?0xffc98420:departureColor,12),new LinearLayout.LayoutParams(-2,-2));
        }
        if(bottom.getChildCount()>0)add(body,bottom);
        detailField(body,"Check-in",f.checkin,"counter");
        detailField(body,"Carousel",f.carousel,"baggage");
        add(panel,body);
        ScrollView scroll=new ScrollView(this);
        scroll.addView(panel);
        AlertDialog dialog=new AlertDialog.Builder(this).setView(scroll).setPositiveButton(tr("Close"),null).show();
        close.setOnClickListener(v->dialog.dismiss());
        dialog.setOnDismissListener(ignored->flag.setTag(null));
    }
    private static final class Snapshot{
        final String key;final long fetched;final ArrayList<Flight> flights=new ArrayList<>();final int arr,dep,duplicates,badTimes;
        Snapshot(FlightLogic.Window w,JSONObject a,JSONObject d,long t)throws Exception{key=w.key();fetched=t;TavApi.validate(a,"ARR",w);TavApi.validate(d,"DEP",w);JSONArray ar=a.getJSONArray("flights"),de=d.getJSONArray("flights");arr=ar.length();dep=de.length();Map<String,Flight> m=new LinkedHashMap<>();int bad=0;for(JSONArray rows:new JSONArray[]{ar,de})for(int i=0;i<rows.length();i++){Flight f=new Flight(rows.getJSONObject(i));if(f.badOptionalTime)bad++;if(!m.containsKey(f.key))m.put(f.key,f);}duplicates=arr+dep-m.size();badTimes=bad;flights.addAll(m.values());Collections.sort(flights,(x,y)->Long.compare(x.scheduled,y.scheduled));}
    }
    private Snapshot readCache(FlightLogic.Window w){try{JSONObject obj=new JSONObject(cache.getString(w.key(),""));return new Snapshot(w,obj.getJSONObject("arr"),obj.getJSONObject("dep"),obj.getLong("fetched"));}catch(Exception e){return null;}}
    private void saveCache(FlightLogic.Window w,JSONObject a,JSONObject d,long t)throws JSONException{SharedPreferences.Editor ed=cache.edit().putString(w.key(),new JSONObject().put("arr",a).put("dep",d).put("fetched",t).toString());ArrayList<String> keys=new ArrayList<>(cache.getAll().keySet());keys.remove(w.key());Collections.sort(keys,(x,y)->Long.compare(cacheTime(y),cacheTime(x)));for(int i=3;i<keys.size();i++)ed.remove(keys.get(i));ed.apply();}
    private long cacheTime(String key){try{return new JSONObject(cache.getString(key,"")).getLong("fetched");}catch(Exception e){return 0;}}
    private void refresh(){
        final int id=++generation;final FlightLogic.Window w=FlightLogic.window(System.currentTimeMillis(),next,startMin,endMin);busy=true;error="";if(snapshot!=null&&!snapshot.key.equals(w.key()))snapshot=null;render();
        coordinator.execute(()->{if(id!=generation)return;Snapshot cached=readCache(w);if(cached!=null)handler.post(()->{if(id==generation&&snapshot==null){snapshot=cached;render();}});
            Future<JSONObject> ar=network.submit(()->TavApi.fetch("ARR",w)),de=network.submit(()->TavApi.fetch("DEP",w));try{JSONObject a=ar.get(),d=de.get();long t=System.currentTimeMillis();Snapshot s=new Snapshot(w,a,d,t);saveCache(w,a,d,t);handler.post(()->{if(id!=generation)return;snapshot=s;busy=false;error="";render();});}catch(Exception ex){ar.cancel(true);de.cancel(true);Throwable cause=ex.getCause()==null?ex:ex.getCause();String message=cause.getClass().getSimpleName()+": "+String.valueOf(cause.getMessage());handler.post(()->{if(id!=generation)return;busy=false;error=message;if(snapshot==null)snapshot=cached;render();});}
        });
    }
    private boolean match(String s,String q){return s.toLowerCase(Locale.ROOT).contains(q.toLowerCase(Locale.ROOT));}
    private void render(){if(window==null)return;long now=System.currentTimeMillis();FlightLogic.Window w=FlightLogic.window(now,next,startMin,endMin);window.setText(time(w.start)+" → "+time(w.end));progress.setVisibility(busy?View.VISIBLE:View.INVISIBLE);refresh.setEnabled(!busy);refresh.setAlpha(busy?0.45f:1f);boolean hasFilter=!airline.isEmpty()||!route.isEmpty()||!flight.isEmpty();filter.setImageDrawable(icon(hasFilter?"settings_active":"settings",hasFilter?0xffffdc85:Color.WHITE,24));filter.setContentDescription(hasFilter?tr("Options — filters active"):tr("Options"));if(Build.VERSION.SDK_INT>=26)filter.setTooltipText(filter.getContentDescription());
        arrStats.setVisibility(direction==2?View.GONE:View.VISIBLE);depStats.setVisibility(direction==1?View.GONE:View.VISIBLE);
        ArrayList<Flight> visible=new ArrayList<>();if(snapshot==null||!snapshot.key.equals(w.key())){stats.show(null);arrStats.show(null);depStats.show(null);String[] labels={"total","done","cancel","divert"};for(int i=0;i<totals.length;i++)totals[i].setText("— "+tr(labels[i]));
            int c=busy?arrivalColor:0xffd84a4a;styleBadge(sync,busy?"refresh":"warning",c);sync.setText(busy?tr("Syncing"):error.isEmpty()?tr("No data"):tr("Error"));listTitle.setText(tr("Flights"));adapter.update(visible);return;}
        FlightLogic.Counts counts=new FlightLogic.Counts(),arr=new FlightLogic.Counts(),dep=new FlightLogic.Counts();
        for(Flight f:snapshot.flights){if(!w.includesFlight(f.arrival,f.scheduled,f.estimated)||(direction==1&&!f.arrival)||(direction==2&&f.arrival)||(!match(f.airline,airline)&&!match(f.number,airline))||(!match(f.route,route)&&!match(f.city,route)&&!match(f.cityEn,route))||!match(f.number,flight))continue;
            FlightLogic.Status s=f.status(now);counts.add(s.state);(f.arrival?arr:dep).add(s.state);if(!summary&&(showAll||s.state.isOpen()))visible.add(f);
        }
        stats.show(counts);arrStats.show(arr);depStats.show(dep);arrStats.setVisibility(direction==2?View.GONE:View.VISIBLE);depStats.setVisibility(direction==1?View.GONE:View.VISIBLE);
        int[] values={counts.total(),counts.completed,counts.cancelled,counts.diverted};String[] labels={"total","done","cancel","divert"};for(int i=0;i<totals.length;i++)totals[i].setText(values[i]+" "+tr(labels[i]));
        boolean stale=!error.isEmpty()||now-snapshot.fetched>300000;styleBadge(sync,busy?"refresh":stale?"warning":"check",busy?arrivalColor:stale?0xffd18a25:departureColor);sync.setText(busy?tr("Syncing"):(stale?tr("Stale")+" ":"")+FlightLogic.fmt(snapshot.fetched,"HH:mm"));sync.setContentDescription((busy?"Syncing, ":stale?"Stale, ":"Synced, ")+time(snapshot.fetched));
        listTitle.setText(summary?tr("Summary only"):(showAll?tr("All flights"):tr("Open flights"))+" · "+visible.size());adapter.update(visible);
    }
    private final class FlightAdapter extends BaseAdapter{
        ArrayList<Flight> rows=new ArrayList<>();void update(ArrayList<Flight> r){rows=r;notifyDataSetChanged();}public int getCount(){return rows.size();}public Flight getItem(int i){return rows.get(i);}public long getItemId(int i){return i;}
        public View getView(int i,View recycled,android.view.ViewGroup parent){
            LinearLayout item=recycled instanceof LinearLayout?(LinearLayout)recycled:row();item.removeAllViews();item.setPadding(dp(8),dp(3),dp(8),dp(3));item.setMinimumHeight(dp(48));item.setBackgroundColor(i%2==0?bg:mix(bg,headerBg,0.43f));
            Flight f=getItem(i);FlightLogic.Status s=f.status(System.currentTimeMillis());int dirColor=f.arrival?arrivalColor:departureColor;
            LinearLayout directionBox=col();directionBox.setGravity(Gravity.CENTER);directionBox.setBackground(shape(mix(bg,dirColor,0.10f),0,5));directionBox.setPadding(dp(3),dp(3),dp(3),dp(3));ImageView directionIcon=new ImageView(MainActivity.this);directionIcon.setImageDrawable(icon("plane",dirColor,20));directionIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
            logos.bind(directionIcon,f.logo);
            directionBox.addView(directionIcon,new LinearLayout.LayoutParams(dp(26),dp(22)));TextView directionText=text(f.arrival?"ARR":"DEP",9,dirColor,true);directionText.setGravity(Gravity.CENTER);
            directionText.setCompoundDrawablesRelative(icon(f.arrival?"arrive":"depart",dirColor,12),null,null,null);
            directionText.setCompoundDrawablePadding(dp(2));
            directionBox.addView(directionText,new LinearLayout.LayoutParams(-2,-2));directionBox.setContentDescription((f.arrival?tr("Arrival")+" ":tr("Departure")+" ")+f.airline);LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(dp(42),-2);bp.rightMargin=dp(7);item.addView(directionBox,bp);
            LinearLayout left=col();TextView primary=text("",14,fg,true);SpannableStringBuilder line=new SpannableStringBuilder(f.number+"  ");colored(line,f.route,dirColor);primary.setText(line);add(left,primary);
            TextView remark=badge(s.displayLabel(),statusIcon(s),s.color,11);remark.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(-2,-2);rp.topMargin=dp(2);left.addView(remark,rp);weighted(item,left);
            boolean compact=getResources().getConfiguration().screenWidthDp<370||getResources().getConfiguration().fontScale>1.15f;
            LinearLayout right=col();right.setGravity(Gravity.END);right.setPadding(dp(5),0,0,0);TextView scheduled=text(time(f.scheduled),13,fg,true);scheduled.setGravity(Gravity.END);scheduled.setHorizontallyScrolling(false);
            int dateWidth=(int)Math.ceil(scheduled.getPaint().measureText(scheduled.getText().toString()))+dp(5);
            right.addView(scheduled,new LinearLayout.LayoutParams(compact?-1:dateWidth,-2));
            LinearLayout sub=compact?col():row();sub.setGravity(Gravity.END);if(f.estimated!=null&&f.estimated!=f.scheduled){TextView est=badge(FlightLogic.fmt(f.estimated,"HH:mm"),"clock",s.delayed?0xffc98420:muted,10);sub.addView(est);}if(!f.gate.isEmpty()){TextView gate=badge(f.gate,"gate",muted,10);gate.setContentDescription(tr("Gate")+" "+f.gate);gate.setMaxWidth(dp(68));LinearLayout.LayoutParams gp=new LinearLayout.LayoutParams(-2,-2);if(sub.getChildCount()>0)gp.leftMargin=dp(3);sub.addView(gate,gp);}if(sub.getChildCount()>0){LinearLayout.LayoutParams sp=new LinearLayout.LayoutParams(-2,-2);sp.topMargin=dp(2);right.addView(sub,sp);}if(compact)cell(item,right,.9f);else item.addView(right,new LinearLayout.LayoutParams(-2,-2));return item;
        }
    }
    @Override protected void onResume(){super.onResume();updates.resume();active=true;handler.removeCallbacks(tick);handler.postDelayed(tick,1000);}
    @Override protected void onPause(){active=false;handler.removeCallbacks(tick);super.onPause();}
    @Override protected void onDestroy(){generation++;active=false;handler.removeCallbacksAndMessages(null);coordinator.shutdownNow();network.shutdownNow();updates.close();logos.close();super.onDestroy();}
}
