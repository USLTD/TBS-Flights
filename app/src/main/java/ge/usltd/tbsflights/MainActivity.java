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
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.util.*;
import java.util.concurrent.*;

public final class MainActivity extends Activity {
    // Use a solid, theme-independent surface behind transparent airline tails.
    private static final int TAIL_BG=0xff303b49, TAIL_EDGE=0xff536579, TAIL_ICON=0xffdce7f3;
    private final ExecutorService coordinator=Executors.newSingleThreadExecutor(), network=Executors.newFixedThreadPool(2);
    private final Handler handler=new Handler(Looper.getMainLooper());
    private Updates updates;
    private int startMin,endMin,lead,density;
    private boolean black,grouped,onlyPins;
    private String badgeFilter="",forecast="";
    private final Set<String> pins=new HashSet<>(),folded=new HashSet<>();
    private final Map<String,String> changed=new HashMap<>();
    private TextView outlook,pinned,groupButton,clearBadge;
    private RadioGroup directions;
    private AirlineLogos logos;
    private SharedPreferences prefs;
    private boolean next,showAll,summary,auto=true,active,busy,dark;
    private int direction=0; private volatile int generation=0; private String airline="",route="",flight="";
    private int bg,fg,muted,accent,headerBg,dividerColor,arrivalColor,departureColor;
    private TextView window,sync,listTitle,firstDay; private CountRow stats,arrStats,depStats; private TextView[] totals; private ImageButton refresh,filter; private ProgressBar progress;private ListView list;private FlightAdapter adapter;private Snapshot snapshot; private String error="";
    private boolean offline,observingNetwork;
    private long lastTry;
    private String requested="";
    private android.net.ConnectivityManager connectivity;
    private final android.net.ConnectivityManager.NetworkCallback networkState=new android.net.ConnectivityManager.NetworkCallback(){
        @Override public void onLost(android.net.Network network){handler.post(MainActivity.this::connectionChanged);}
        @Override public void onAvailable(android.net.Network network){handler.post(MainActivity.this::connectionChanged);}
    };
    private boolean disconnected(){
        return connectivity!=null&&connectivity.getActiveNetwork()==null;
    }
    private void connectionChanged(){
        boolean lost=disconnected();
        if(!active||offline==lost)return;
        offline=lost;
        if(!offline&&(auto||snapshot==null)){refresh();return;}
        render();
    }
    private final Runnable tick=new Runnable(){
        public void run(){
            if(!active)return;
            connectionChanged();
            long now=System.currentTimeMillis();
            boolean changedDuty=!range(now).key().equals(requested);
            boolean expired=auto&&!offline&&now-lastTry>=prefs.getInt("refreshMin",2)*60000L;
            if(changedDuty||!busy&&expired)refresh();else render();
            handler.postDelayed(this,30000);
        }
    };
    private boolean stale(){
        return offline||!error.isEmpty()||snapshot==null||System.currentTimeMillis()-snapshot.fetched>300000;
    }
    private String reportTime(){
        return FlightLogic.fmt(snapshot.fetched,FlightLogic.midnight(snapshot.fetched)==FlightLogic.midnight(System.currentTimeMillis())?"HH:mm":"dd/MM HH:mm");
    }
    private void syncInfo(){
        String label=(offline?tr("Offline")+"\n":!error.isEmpty()?tr("Refresh failed")+"\n":"")+
            (snapshot==null?tr("No schedule saved for this duty"):tr("Last sync")+" · "+time(snapshot.fetched)+" · "+tr("Tbilisi time"));
        if(snapshot!=null&&stale())label+="\n\n"+tr("Times keep updating. Status and gate are from the last sync.");
        AlertDialog.Builder popup=new AlertDialog.Builder(this).setTitle(tr("Flight data")).setMessage(label)
            .setNegativeButton(tr("Close"),null);
        if(!busy&&!offline)popup.setPositiveButton(tr("Refresh flights"),(d,w)->refresh());
        surface(popup.show());
    }
    private TextView statusBadge(Flight f,FlightLogic.Status s,int size){
        boolean past=f.actual==null&&Board.eta(f)+60000L<=System.currentTimeMillis()&&s.state.isOpen();
        boolean saved=!s.remark.isEmpty()&&s.state.isOpen()&&(stale()||past);
        String label=s.remark.isEmpty()?(past?"Overdue":s.delayed?"Delayed":"Scheduled"):s.remark;
        int color=saved||s.delayed&&s.remark.isEmpty()?0xffc98420:s.color;
        return badge((saved?tr("Saved")+" · ":"")+tr(label),statusIcon(s),color,size);
    }
    @Override public void onCreate(Bundle state){
        prefs=getSharedPreferences("settings",MODE_PRIVATE);
        black=prefs.getBoolean("black",false);
        lead=prefs.getInt("lead",120);
        density=Math.max(0,Math.min(2,prefs.getInt("density",1)));
        grouped=prefs.getBoolean("grouped",false);
        pins.addAll(prefs.getStringSet("pins",Collections.emptySet()));
        dark=black||(getResources().getConfiguration().uiMode&Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES;setTheme(dark?android.R.style.Theme_Material_NoActionBar:android.R.style.Theme_Material_Light_NoActionBar);super.onCreate(state);
        bg=dark?0xff101820:Color.WHITE;fg=dark?0xffe6edf5:0xff182633;muted=dark?0xffa4b4c5:0xff536575;accent=dark?0xff172c40:0xff183c5b;
        headerBg=dark?0xff18232e:0xfff0f5fa;dividerColor=dark?0xff2a3948:0xffdbe5ed;arrivalColor=dark?0xff8ec5ee:0xff226a99;departureColor=dark?0xff91d0ad:0xff287648;
        if(black)bg=headerBg=accent=Color.BLACK;
        getWindow().setStatusBarColor(accent);getWindow().setNavigationBarColor(bg);getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);

        Ui.ka=prefs.getBoolean("ka","ka".equals(Locale.getDefault().getLanguage()));
        startMin=prefs.getInt("startMin",590);
        endMin=prefs.getInt("lastMin",590);
        incomingDate=prefs.getLong("incomingDate",0);
        next=prefs.getBoolean("next",false);direction=prefs.getInt("direction",0);showAll=prefs.getBoolean("all",false);summary=prefs.getBoolean("summary",false);auto=prefs.getBoolean("auto",true);airline=prefs.getString("airline","");route=prefs.getString("route","");flight=prefs.getString("flight","");
        connectivity=(android.net.ConnectivityManager)getSystemService(CONNECTIVITY_SERVICE);
        offline=disconnected();
        logos=new AirlineLogos(getCacheDir());
        Journal.prune(this,false);buildUi();render();refresh();WatchJob.schedule(this);
    }
    // Density affects the board. Platform font scaling and natural wrapping remain enabled.
    private int sizeFor(int compact,int normal,int comfortable){
        return density==0?compact:density==2?comfortable:normal;
    }
    private int dp(float v){return Math.round(v*getResources().getDisplayMetrics().density);}
    private TextView text(String s,int size,int color,boolean bold){TextView t=new TextView(this);t.setText(tr(s));t.setFontFeatureSettings("tnum");t.setTextSize(size*Math.max(.9f,Math.min(1.1f,getResources().getConfiguration().screenWidthDp/380f)));t.setTextColor(color);t.setIncludeFontPadding(false);if(bold)t.setTypeface(null,Typeface.BOLD);return t;}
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
        int h=dp(sizeFor(4,5,6)),v=dp(sizeFor(1,2,3));
        t.setPadding(h,v,h,v);t.setMinHeight(dp(sizeFor(17,20,24)));t.setGravity(Gravity.CENTER);
        t.setCompoundDrawablesRelative(glyph==null?null:icon(glyph,readable(color),sizeFor(11,13,15)),null,null,null);t.setCompoundDrawablePadding(dp(3));
    }
    private TextView badge(String value,String glyph,int color,int size){TextView t=text(value,Math.max(10,size+sizeFor(-1,0,1)),color,true);styleBadge(t,glyph,color);return t;}
    private void cell(LinearLayout parent,View view,float weight){LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,weight);if(parent.getChildCount()>0)lp.leftMargin=dp(3);parent.addView(view,lp);}
    private RadioGroup segments(String[] labels,String[] icons,int base,int selected){
        RadioGroup g=new RadioGroup(this);g.setOrientation(RadioGroup.HORIZONTAL);g.setPadding(0,dp(2),0,dp(2));
        Configuration cfg=getResources().getConfiguration();
        boolean directions=base==1010||base==1400;
        boolean narrow=cfg.screenWidthDp/cfg.fontScale<(Ui.ka?405:355);
        for(int i=0;i<labels.length;i++){
            RadioButton b=new RadioButton(this);b.setId(base+i);b.setText(tr(labels[i]));b.setTextSize(base==1200?12:sizeFor(11,12,14));b.setTypeface(null,Typeface.BOLD);b.setIncludeFontPadding(false);b.setGravity(Gravity.CENTER);b.setButtonDrawable((Drawable)null);b.setMinHeight(0);b.setMinimumHeight(0);b.setMinWidth(0);b.setMinimumWidth(0);b.setPadding(dp(3),dp(3),dp(3),dp(3));b.setMinHeight(dp(base==1200?36:sizeFor(30,34,39)));b.setSingleLine(false);b.setEllipsize(null);
            StateListDrawable states=new StateListDrawable();states.addState(new int[]{android.R.attr.state_checked},shape(black?0xff20384d:accent,0,5));states.addState(new int[]{},shape(bg,dividerColor,5));
            b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x337f9fbd),states,shape(Color.WHITE,0,5)));
            ColorStateList colors=new ColorStateList(new int[][]{new int[]{android.R.attr.state_checked},new int[]{}},new int[]{Color.WHITE,fg});b.setTextColor(colors);
            if(icons!=null&&icons[i]!=null&&!narrow){Drawable d=icon(icons[i],fg,15);d.setTintList(colors);b.setCompoundDrawablesRelative(d,null,null,null);b.setCompoundDrawablePadding(dp(3));}
            RadioGroup.LayoutParams lp=new RadioGroup.LayoutParams(0,-1,directions?new float[]{.75f,1f,1.25f}[i]:1f);if(i>0)lp.leftMargin=dp(4);g.addView(b,lp);
        }g.check(base+selected);return g;
    }
    private final class CountRow extends LinearLayout{
        final TextView label,counterOpen,boarding,lastCall;final String name;
        CountRow(String name,String glyph,int color,boolean large){super(MainActivity.this);this.name=tr(name);setOrientation(HORIZONTAL);setGravity(Gravity.CENTER_VERTICAL);setPadding(0,dp(1),0,dp(1));
            label=text(this.name+" —",large?sizeFor(13,14,16):sizeFor(12,13,15),color,true);if(glyph!=null&&getResources().getConfiguration().screenWidthDp>=345)leading(label,glyph,color,14);
            addView(label,new LinearLayout.LayoutParams(0,-2,Ui.ka?1.95f:2.14f));
            counterOpen=badge("—","counter",0xff6f58e7,12);boarding=badge("—","boarding",0xffff0000,12);lastCall=badge("—","last_call",0xffff0000,12);
            if(large){
                for(String heading:new String[]{"Counter","Boarding","Last call"}){
                    TextView title=text(heading,sizeFor(10,11,12),muted,true);
                    title.setGravity(Gravity.CENTER);
                    cell(this,title,Ui.ka&&heading.equals("Last call")?1.2f:1);
                }
            }else{
                cell(this,counterOpen,1);cell(this,boarding,1);cell(this,lastCall,Ui.ka?1.2f:1);
            }
            if(!large){
                bind(counterOpen,FlightLogic.State.COUNTER_OPEN);
                bind(boarding,FlightLogic.State.BOARDING);
                bind(lastCall,FlightLogic.State.LAST_CALL);
            }
            show(null);
        }
        private void bind(TextView v,FlightLogic.State state){
            v.setMinHeight(dp(sizeFor(28,31,36)));
            v.setOnClickListener(view->{
                if(direction!=0&&!name.equals(tr(direction==1?"Arrivals":"Departures")))directions.check(1010);
                String value=name+" · "+category(state);
                badgeFilter=badgeFilter.equals(value)?"":value;
                slotStart=0;preset=null;onlyPins=false;
                folded.clear();
                render();list.setSelection(0);
            });
        }
        void show(FlightLogic.Counts c){label.setText(name+" "+(c==null?"—":c.remaining));
            if(counterOpen.getParent()==null)return;
            TextView[] views={counterOpen,boarding,lastCall};String[] names={"Counter open","Boarding","Last call"};int[] values=c==null?new int[]{0,0,0}:new int[]{c.counterOpen,c.boarding,c.lastCall};
            label.setContentDescription(name+" · "+tr("Remaining")+" "+(c==null?tr("Data unavailable"):c.remaining));for(int i=0;i<views.length;i++){views[i].setText(c==null?"—":"+"+values[i]);views[i].setContentDescription(name+" "+tr(names[i])+" "+(c==null?tr("Data unavailable"):values[i]));}
        }
    }
    private String statusIcon(FlightLogic.Status s){
        switch(s.state){case COUNTER_OPEN:return "counter";case BOARDING:return "boarding";case LAST_CALL:return "last_call";case GATE_CLOSED:return "gate_closed";case COMPLETED:return "check";case CANCELLED:return "cancel";case DIVERTED:return "divert";default:break;}
        if("Delayed".equals(s.phase))return "clock";
        if(s.remark.trim().isEmpty())return s.overdue?"warning":"clock";switch(s.remark.trim().toUpperCase(Locale.ROOT)){case "ON TIME":case "DELAYED":return "clock";case "COUNTER OPEN":return "counter";case "GO TO GATE":return "go_gate";default:return "info";}
    }
    private CheckBox check(String s,boolean checked){CheckBox c=new CheckBox(this);c.setTextSize(14);c.setMinHeight(dp(35));c.setText(tr(s));c.setTextColor(fg);c.setChecked(checked);return c;}
    private void buildUi(){
        LinearLayout root=col();root.setBackgroundColor(bg);
        LinearLayout top=row();top.setPadding(dp(12),0,dp(2),0);top.setBackgroundColor(accent);top.setMinimumHeight(dp(44));
        TextView title=text("TBS Flights",18,Color.WHITE,true);leading(title,"plane",Color.WHITE,23);weighted(top,title);
        ImageButton update=action("update","App updates");
        top.addView(update,new LinearLayout.LayoutParams(dp(46),dp(44)));
        updates=new Updates(this,update);
        refresh=action("refresh","Refresh flights");top.addView(refresh,new LinearLayout.LayoutParams(dp(46),dp(44)));refresh.setOnClickListener(v->refresh());
        filter=action("settings",tr("Options"));top.addView(filter,new LinearLayout.LayoutParams(dp(46),dp(44)));filter.setOnClickListener(v->filters());add(root,top);
        progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);progress.setIndeterminate(true);root.addView(progress,new LinearLayout.LayoutParams(-1,dp(2)));progress.setVisibility(View.INVISIBLE);
        LinearLayout header=col();header.setBackgroundColor(headerBg);header.setPadding(dp(7),0,dp(7),0);
        periods=segments(new String[]{"On duty","Incoming"},null,1001,next?1:0);
        for(int i=0;i<2;i++){
            final boolean upcoming=i==1;
            periods.getChildAt(i).setOnClickListener(v->{
                next=upcoming;incomingDate=FlightLogic.dutyDate(System.currentTimeMillis())+FlightLogic.DAY;
                saveSettings();navigate(0);
            });
        }
        add(header,periods);
        LinearLayout dates=row();window=text("",12,muted,true);leading(window,"calendar",muted,13);weighted(dates,window);window.setOnClickListener(v->calendar());window.setMinHeight(dp(28));window.setGravity(Gravity.CENTER_VERTICAL);sync=badge("—","refresh",muted,10);dates.addView(sync);sync.setMaxWidth(dp(116));sync.setMinHeight(dp(26));sync.setOnClickListener(v->syncInfo());add(header,dates);
        stats=new CountRow("Remaining",null,fg,true);arrStats=new CountRow("Arrivals","arrive",arrivalColor,false);depStats=new CountRow("Departures","depart",departureColor,false);add(header,stats);add(header,arrStats);add(header,depStats);
        Configuration cfg=getResources().getConfiguration();
        float readableWidth=cfg.screenWidthDp/cfg.fontScale;
        boolean splitMetrics=readableWidth<(Ui.ka?560:310);
        boolean withIcons=splitMetrics||readableWidth>=sizeFor(447,480,510);
        LinearLayout metrics=col();
        metrics.setPadding(0,dp(2),0,dp(1));
        totals=new TextView[4];
        String[] symbols={"list","check","cancel","divert"};
        int[] colors={muted,departureColor,0xffd84a4a,0xffb07830};
        LinearLayout line=null;
        for(int i=0;i<totals.length;i++){
            if(i==0||splitMetrics&&i==2){
                line=row();
                if(i>0)line.setPadding(0,dp(3),0,0);
                add(metrics,line);
            }
            TextView metric=badge("—",withIcons?symbols[i]:null,colors[i],11);
            metric.setPadding(dp(2),dp(2),dp(2),dp(2));
            totals[i]=metric;
            cell(line,metric,splitMetrics?1:new float[]{1,1.15f,1.03f,.96f}[i]);
            metric.getLayoutParams().height=ViewGroup.LayoutParams.MATCH_PARENT;
        }
        metrics.setOnClickListener(v->surface(new AlertDialog.Builder(this).setTitle(tr("Count details"))
            .setMessage(tr("Counted includes remaining, completed, cancelled and diverted flights. Check-in open, boarding and last call are separate. Gate closed is excluded.")+"\n\n"+tr("Active includes remaining flights and the three separate groups."))
            .setPositiveButton(tr("Close"),null).show()));
        add(header,metrics);
        summaryPanel=header;
        boolean smallScreen=cfg.screenHeightDp/cfg.fontScale<(splitMetrics?590:500);
        if(!smallScreen)add(root,header);
        miniBar=row();miniBar.setBackgroundColor(headerBg);miniBar.setVisibility(View.GONE);
        mini=text("",12,fg,true);pad(mini,7);weighted(miniBar,mini);
        mini.setOnClickListener(v->{if(smallScreen)list.setSelection(0);expanded=true;summaryPanel.setVisibility(View.VISIBLE);miniBar.setVisibility(View.GONE);});
        jump=text("Jump to now",12,arrivalColor,true);pad(jump,8);jump.setOnClickListener(v->jumpNow());
        miniBar.addView(jump);add(root,miniBar);
        if(smallScreen){LinearLayout wrapper=col();add(wrapper,header);header=wrapper;}else header=col();
        header.setPadding(dp(7),0,dp(7),0);
        RadioGroup dirs=segments(new String[]{"Both","Arrivals","Departures"},new String[]{"plane","arrive","depart"},1010,direction);directions=dirs;dirs.setOnCheckedChangeListener((g,id)->{resetList();direction=id-1010;saveSettings();render();});add(header,dirs);
        LinearLayout actions=row();
        outlook=badge("Outlook","clock",arrivalColor,11);
        pinned=badge("Pinned",null,muted,11);
        groupButton=badge("Group by hour","list",muted,11);
        for(TextView v:new TextView[]{outlook,pinned,groupButton}){
            v.setMinHeight(dp(sizeFor(30,34,39)));
            cell(actions,v,v==outlook?1.4f:Ui.ka&&v==pinned?1.3f:1);
        }
        add(header,actions);
        outlook.setOnClickListener(v->chart());
        pinned.setOnClickListener(v->{slotStart=0;preset=null;onlyPins=!onlyPins;badgeFilter="";folded.clear();render();});
        strip=new Flow();add(header,strip);toolbar();
        groupButton.setOnClickListener(v->{grouped=!grouped;folded.clear();prefs.edit().putBoolean("grouped",grouped).apply();render();});
        clearBadge=badge("","close",arrivalColor,12);
        clearBadge.setMinHeight(dp(35));
        clearBadge.setOnClickListener(v->{resetList();render();});
        add(header,clearBadge);
        LinearLayout listInfo=row();listInfo.setPadding(0,dp(3),0,dp(4));
        firstDay=text("",sizeFor(11,12,13),arrivalColor,true);
        firstDay.setMaxWidth(dp(Math.round(cfg.screenWidthDp*.47f)));
        listInfo.addView(firstDay);
        listTitle=text("",11,muted,true);weighted(listInfo,listTitle);
        add(header,listInfo);
        list=new BoardList();list.setCacheColorHint(Color.TRANSPARENT);list.setDivider(new android.graphics.drawable.ColorDrawable(dividerColor));list.setDividerHeight(dp(1));list.addHeaderView(header,null,false);adapter=new FlightAdapter();list.setAdapter(adapter);root.addView(list,new LinearLayout.LayoutParams(-1,0,1));setContentView(root);
        list.setOnScrollListener(new AbsListView.OnScrollListener(){
            public void onScrollStateChanged(AbsListView l,int state){}
            public void onScroll(AbsListView l,int first,int count,int total){
                if(first==0&&l.getChildCount()>0&&l.getChildAt(0).getTop()>=0)expanded=false;
                boolean small=first>0&&!expanded;
                if(!smallScreen)summaryPanel.setVisibility(small?View.GONE:View.VISIBLE);
                miniBar.setVisibility(small?View.VISIBLE:View.GONE);
            }
        });
        list.setOnItemLongClickListener((parent,view,pos,id)->{
            Object obj=parent.getItemAtPosition(pos);
            if(!(obj instanceof Flight))return false;
            quick((Flight)obj);return true;
        });
        list.setOnItemClickListener((parent,view,pos,id)->{Object obj=parent.getItemAtPosition(pos);if(obj instanceof Flight)details((Flight)obj);
            if(obj instanceof String&&!((String)obj).startsWith("#")){
                String key=(String)obj;
                if(!folded.add(key))folded.remove(key);
                render();
            }});
    }
    private void saveSettings(){prefs.edit().putLong("incomingDate",incomingDate).putBoolean("next",next).putInt("direction",direction).putBoolean("all",showAll).putBoolean("summary",summary).putBoolean("auto",auto).putString("airline",airline).putString("route",route).putString("flight",flight).apply();}
    private Button clockPicker(String caption,int[] minutes,int index){
        Button b=command(caption,null);
        b.setTextSize(13);b.setSingleLine(false);b.setEllipsize(null);
        Runnable draw=()->b.setText(tr(caption)+"  "+String.format(Locale.US,"%02d:%02d",minutes[index]/60,minutes[index]%60));
        draw.run();
        b.setOnClickListener(v->new TimePickerDialog(this,(view,h,m)->{
            minutes[index]=h*60+m;
            draw.run();
        },minutes[index]/60,minutes[index]%60,true).show());
        return b;
    }
    private void pair(LinearLayout form,View first,View second){
        Configuration cfg=getResources().getConfiguration();
        if(cfg.screenWidthDp/cfg.fontScale<345){
            add(form,first);add(form,second);return;
        }
        LinearLayout line=row();cell(line,first,1);cell(line,second,1);add(form,line);
    }
    AlertDialog surface(AlertDialog dialog){
        for(int which:new int[]{-1,-2,-3}){
            Button b=dialog.getButton(which);
            if(b!=null){
                b.setAllCaps(false);b.setSingleLine(false);b.setEllipsize(null);
                b.setMinWidth(0);b.setMinimumWidth(0);b.setTextSize(14);
                if(black)b.setTextColor(arrivalColor);
            }
        }
        if(black&&dialog.getWindow()!=null){
            dialog.getWindow().setBackgroundDrawable(new android.graphics.drawable.InsetDrawable(
                shape(bg,dividerColor,12),dp(8)));
        }
        return dialog;
    }
    private void filters(){
        LinearLayout form=col();form.setPadding(dp(12),dp(3),dp(12),dp(4));CheckBox aAll=check("Show all flights",showAll),aSummary=check(tr("Summary only"),summary),aAuto=check("Auto refresh",auto);add(form,aAll);pair(form,aSummary,aAuto);
        CheckBox amoled=check("AMOLED black",black);
        CheckBox language=check("ქართული",Ui.ka);
        pair(form,amoled,language);
        add(form,text("Layout",13,muted,true));
        RadioGroup layout=segments(new String[]{"Compact","Normal","Comfortable"},null,1200,density);
        add(form,layout);

        int[] minutes={startMin,endMin};
        add(form,command("Sector rotation",v->rotation()));
        LinearLayout timing=col();
        add(timing,text("Arrivals use the 10:00 to 10:00 duty. Departures include check-in already in progress and openings through the selected minute tomorrow.",13,muted,false));
        pair(timing,clockPicker("Active from",minutes,0),clockPicker("Last opening (inclusive)",minutes,1));
        timing.setVisibility(View.GONE);
        add(form,command("▸ "+tr("Check-in times · Tbilisi"),v->{
            boolean show=timing.getVisibility()!=View.VISIBLE;timing.setVisibility(show?View.VISIBLE:View.GONE);
            ((Button)v).setText((show?"▾ ":"▸ ")+tr("Check-in times · Tbilisi"));
        }));
        add(form,timing);
        TextView leadLabel=text("",13,muted,true);
        add(timing,leadLabel);
        SeekBar slider=new SeekBar(this);
        slider.setMax(345);
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar b,int value,boolean user){leadLabel.setText(tr("Check-in before departure (min)")+" · "+(value+15));}
            public void onStartTrackingTouch(SeekBar b){}
            public void onStopTrackingTouch(SeekBar b){}
        });
        slider.setProgress(lead-15);
        leadLabel.setText(tr("Check-in before departure (min)")+" · "+lead);
        add(timing,slider);
        add(timing,command("Airline and destination rules",v->leads()));
        add(form,text("Row details",14,fg,true));
        CheckBox gates=check("Gate",prefs.getBoolean("gate",true)),eta=check("Countdown",prefs.getBoolean("eta",true)),
            counters=check("Check-in",prefs.getBoolean("counter",false)),bags=check("Carousel",prefs.getBoolean("bags",false));
        pair(form,gates,eta);pair(form,counters,bags);
        CheckBox changes=check("Show changes on rows",prefs.getBoolean("showChanges",true));
        add(form,changes);
        EditText a=new EditText(this),r=new EditText(this),f=new EditText(this);a.setHint(tr("Airline name or code"));r.setHint(tr("Route or city"));f.setHint(tr("Flight number"));a.setText(airline);r.setText(route);f.setText(flight);
        LinearLayout fields=col();add(fields,a);add(fields,r);add(fields,f);
        boolean filtered=!airline.isEmpty()||!route.isEmpty()||!flight.isEmpty();
        fields.setVisibility(filtered?View.VISIBLE:View.GONE);
        Button toggle=command("Filters",v->{
            boolean open=fields.getVisibility()!=View.VISIBLE;
            fields.setVisibility(open?View.VISIBLE:View.GONE);
            ((Button)v).setText((open?"▾ ":"▸ ")+tr("Filters"));
            if(open)fields.post(()->fields.requestRectangleOnScreen(new android.graphics.Rect(0,0,fields.getWidth(),fields.getHeight())));
        });
        toggle.setText((filtered?"▾ ":"▸ ")+tr("Filters"));
        add(form,toggle);add(form,fields);
        pair(form,command("Refresh and alerts",v->alertsSetup()),command("Settings and data",v->storageSetup()));
        ScrollView scroll=new ScrollView(this);scroll.addView(form);scroll.setScrollbarFadingEnabled(false);
        surface(new AlertDialog.Builder(this).setTitle(tr("Options")).setIcon(icon("settings",muted,24)).setView(scroll).setPositiveButton(tr("Apply"),(d,w)->{
            String newAirline=a.getText().toString().trim(),newRoute=r.getText().toString().trim(),newFlight=f.getText().toString().trim();
            // Re-render display changes locally. A fetch would discard the current
            // change notices and resetting the list would also clear a live search.
            boolean viewOnly=showAll==aAll.isChecked()&&summary==aSummary.isChecked()&&auto==aAuto.isChecked()
                &&airline.equals(newAirline)&&route.equals(newRoute)&&flight.equals(newFlight)
                &&startMin==minutes[0]&&endMin==minutes[1]&&lead==slider.getProgress()+15;
            showAll=aAll.isChecked();summary=aSummary.isChecked();auto=aAuto.isChecked();
            airline=newAirline;route=newRoute;flight=newFlight;saveSettings();
            startMin=minutes[0];endMin=minutes[1];lead=slider.getProgress()+15;
            if(!viewOnly)resetList();
            int selected=layout.getCheckedRadioButtonId()-1200;
            boolean resize=selected>=0&&selected<=2&&selected!=density;
            if(resize)density=selected;
            prefs.edit().putBoolean("showChanges",changes.isChecked())
                .putBoolean("gate",gates.isChecked()).putBoolean("eta",eta.isChecked()).putBoolean("counter",counters.isChecked()).putBoolean("bags",bags.isChecked()).putInt("lead",lead).putInt("density",density).putBoolean("black",amoled.isChecked()).putInt("startMin",startMin).putInt("lastMin",endMin).putBoolean("ka",language.isChecked()).apply();
            // Recreate fixed summary views as well as the adapter on a density change.
            if(resize||language.isChecked()!=Ui.ka||amoled.isChecked()!=black)recreate();
            else if(viewOnly)render();
            else refresh();
        }).setNeutralButton(tr("Clear filters"),(d,w)->{resetList();airline=route=flight="";showAll=aAll.isChecked();summary=aSummary.isChecked();auto=aAuto.isChecked();saveSettings();render();}).setNegativeButton(tr("Cancel"),null).show());
    }
    private static String time(Long t){return t==null?"—":FlightLogic.fmt(t,"dd/MM HH:mm");}
    private LinearLayout airport(String code,String city,boolean right){
        LinearLayout side=col();
        int gravity=right?Gravity.END:Gravity.START;
        TextView id=text(code.isEmpty()?"—":code,27,Color.WHITE,true);
        id.setGravity(gravity);
        if(Build.VERSION.SDK_INT>=26)id.setAutoSizeTextTypeUniformWithConfiguration(14,27,1,TypedValue.COMPLEX_UNIT_SP);

        add(side,id);
        TextView label=text(DutyData.flag(code)+tr(city),13,0xffcce2f1,false);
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
        TextView key=text(label,13,muted,false);
        leading(key,glyph,muted,17);
        TextView data=text(value,14,fg,true);
        Configuration cfg=getResources().getConfiguration();
        boolean stack=label.equals("Flight notes")||cfg.screenWidthDp/cfg.fontScale<345&&
            (value.length()>12||tr(label).length()>14);
        LinearLayout field=stack?col():row();
        field.setPadding(0,dp(3),0,dp(3));
        if(stack){
            add(field,key);data.setPadding(dp(22),dp(3),0,0);add(field,data);
        }else{
            data.setGravity(Gravity.END);
            cell(field,key,1);cell(field,data,1.25f);
        }
        add(body,field);
    }
    private RouteSheet routeSheet;
    private void details(Flight f){
        routeSheet=new RouteSheet();
        routeSheet.bind(f);
        routeSheet.dialog.show();surface(routeSheet.dialog);
    }
    private final class RouteSheet {
        final ScrollView scroll=new ScrollView(MainActivity.this);
        final LinearLayout container=col();
        final AlertDialog dialog=new AlertDialog.Builder(MainActivity.this).setView(container).create();
        Flight current;
        ImageView logo;
        boolean wasStale,wasPast;
        RouteSheet(){
            dialog.setOnDismissListener(d->{
                if(logo!=null)logo.setTag(null);
                if(routeSheet==this)routeSheet=null;
            });
        }
        void update(long now){
            if(!dialog.isShowing())return;
            for(Flight f:snapshot.flights)if(current.key.equals(f.key)){
                if(current!=f||wasStale!=stale()||wasPast!=(now>=Board.eta(f)+60000L))bind(f);
                return;
            }
        }
        void bind(Flight f){
            current=f;
            wasStale=stale();wasPast=System.currentTimeMillis()>=Board.eta(f)+60000L;
            if(logo!=null)logo.setTag(null);
            int position=scroll.getScrollY();
            View content=routeContent(f,this);
            scroll.removeAllViews();scroll.addView(content);
            if(scroll.getParent()==null)container.addView(scroll,new LinearLayout.LayoutParams(-1,-2));
            if(position>0)scroll.post(()->{
                if(scroll.getChildAt(0)==content)scroll.scrollTo(0,position);
            });
        }
    }
    private View routeContent(Flight f,RouteSheet sheet){
        FlightLogic.Status s=f.status(System.currentTimeMillis());
        LinearLayout panel=col();
        panel.setBackgroundColor(bg);
        LinearLayout header=col();
        header.setBackgroundColor(accent);
        header.setPadding(dp(12),0,dp(12),dp(8));
        LinearLayout head=row();
        ImageView flag=new ImageView(this);
        sheet.logo=flag;
        flag.setScaleType(ImageView.ScaleType.FIT_CENTER);
        flag.setContentDescription(tr("Expand airline logo")+" · "+f.airline);
        flag.setImageDrawable(icon(f.arrival?"arrive":"depart",TAIL_ICON,24));
        flag.setOnClickListener(v->{
            ImageView full=new ImageView(this);
            full.setScaleType(ImageView.ScaleType.FIT_CENTER);
            full.setBackgroundColor(TAIL_BG);pad(full,8);
            full.setImageDrawable(flag.getDrawable().getConstantState().newDrawable(getResources()));
            full.setContentDescription(f.airline);
            full.setAdjustViewBounds(true);
            full.setMaxHeight((int)(getResources().getDisplayMetrics().heightPixels*0.65));
            AlertDialog expanded=new AlertDialog.Builder(this).setTitle(f.airline).setView(full)
                .setPositiveButton(tr("Close"),null).show();
            surface(expanded);full.setOnClickListener(t->expanded.dismiss());
        });
        flag.setEnabled(false);
        logos.bindDetail(flag,f.logo);
        flag.setBackground(shape(TAIL_BG,TAIL_EDGE,8));
        pad(flag,4);
        head.addView(flag,new LinearLayout.LayoutParams(dp(50),dp(50)));
        LinearLayout summary=col();
        summary.setPadding(dp(9),0,0,0);
        add(summary,text(f.number,21,Color.WHITE,true));
        if(!f.airline.isEmpty())add(summary,text(f.airline,13,0xffcce2f1,false));
        weighted(head,summary);
        ImageButton close=action("close","Close flight details");
        head.addView(close,new LinearLayout.LayoutParams(dp(44),dp(44)));
        // Keep the only close button visible while the facts scroll.
        head.setBackgroundColor(accent);head.setPadding(dp(12),dp(10),dp(8),0);
        if(sheet.container.getChildCount()>0)sheet.container.removeViewAt(0);
        sheet.container.addView(head,0,new LinearLayout.LayoutParams(-1,-2));
        LinearLayout route=row();
        route.setGravity(Gravity.TOP);
        route.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        route.setPadding(0,dp(6),0,0);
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
        body.setPadding(dp(12),dp(6),dp(12),dp(10));
        boolean narrow=getResources().getConfiguration().screenWidthDp<350||
            getResources().getConfiguration().fontScale>1.2f;
        LinearLayout info=narrow?col():row();
        TextView date=text(FlightLogic.fmt(f.scheduled,"dd/MM")+(f.arrival?" · "+tr("Arrival"):" · "+tr("Departure")),13,muted,true);
        leading(date,f.arrival?"arrive":"depart",f.arrival?arrivalColor:departureColor,15);
        date.setPadding(0,dp(4),dp(4),dp(4));
        if(narrow)add(info,date);else weighted(info,date);
        TextView status=statusBadge(f,s,12);
        status.setMaxLines(Integer.MAX_VALUE);
        status.setEllipsize(null);
        if(!narrow)status.setMaxWidth(dp(146));
        info.addView(status,new LinearLayout.LayoutParams(-2,-2));
        add(body,info);
        if(snapshot!=null)add(body,text(tr("Last sync")+" · "+time(snapshot.fetched)+" · "+tr("Tbilisi time"),12,muted,false));
        LinearLayout times=row();
        times.setGravity(Gravity.TOP);
        times.setPadding(0,dp(6),0,dp(6));
        weighted(times,detailTime("Scheduled",f.scheduled,f.scheduled));
        if(f.actual!=null||f.estimated!=null&&f.estimated!=f.scheduled){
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
        if(f.actual!=null&&f.estimated!=null&&f.estimated!=f.scheduled&&!f.estimated.equals(f.actual))
            detailField(body,"Estimated",time(f.estimated),"clock");
        LinearLayout bottom=row();
        bottom.setPadding(0,dp(5),0,0);
        if(!f.gate.isEmpty()){
            TextView gate=text(tr("Gate")+" "+f.gate,19,fg,true);
            leading(gate,"gate",departureColor,22);
            weighted(bottom,gate);
        }
        Long reference=f.actual!=null?f.actual:f.estimated;
        if(reference!=null){
            long minutes=(reference-f.scheduled)/FlightLogic.MINUTE;
            if(minutes!=0)bottom.addView(badge((minutes>0?"+":"−")+Ui.duration(minutes),"clock",
                minutes>0?0xffc98420:departureColor,12),new LinearLayout.LayoutParams(-2,-2));
        }
        if(bottom.getChildCount()>0)add(body,bottom);
        detailField(body,"Check-in counter",f.checkin,"counter");
        detailField(body,"Carousel",f.carousel,"baggage");
        detailField(body,"Counted as",category(s.state),"list");
        long dateOfDuty=range(System.currentTimeMillis()).date;
        String duties=secondOnly.contains(f.key)?"":dutyLabel(dateOfDuty);
        if(common.contains(f.key)||secondOnly.contains(f.key))
            duties+=(duties.isEmpty()?"":"\n")+dutyLabel(dateOfDuty+FlightLogic.DAY);
        detailField(body,"Included in",duties,"calendar");
        if(!f.arrival){
            long open=Board.activity(prefs,f),end=Math.max(f.scheduled,Board.eta(f));
            String span=FlightLogic.midnight(open)==FlightLogic.midnight(end)
                ?time(open)+" – "+clock(end):time(open)+" →\n"+time(end);
            detailField(body,"Passenger window",span,"clock");
        }
        JSONObject annotation=DutyData.note(prefs,f);
        detailField(body,"Aircraft type",DutyData.type(annotation,f),"plane");
        detailField(body,"Registration",DutyData.reg(annotation,f),"plane");
        int seats=DutyData.seats(annotation,f),load=prefs.getInt("load",80);
        if(seats>0){
            detailField(body,"Seats",""+seats,"list");
            detailField(body,"Estimated passengers",Math.round(seats*load/100.0)+" ("+load+"%)","list");
        }
        detailField(body,"Flight notes",annotation.optString("note"),"info");
        Button annotateButton=command("Notes and aircraft",null);

        Button pin=command("",null);
        Button permission=permissionButton();
        permission.setVisibility(pins.contains(f.key)?View.VISIBLE:View.GONE);
        pin.setText(tr(pins.contains(f.key)?"Unpin flight":"Pin flight"));
        Button alarm=command("Alerts",v->alerts(f));
        alarm.setVisibility(pins.contains(f.key)?View.VISIBLE:View.GONE);
        pin.setOnClickListener(v->{
            togglePin(f);
            permission.setVisibility(pins.contains(f.key)?View.VISIBLE:View.GONE);
            pin.setText(tr(pins.contains(f.key)?"Unpin flight":"Pin flight"));
            alarm.setVisibility(pins.contains(f.key)?View.VISIBLE:View.GONE);
        });
        pair(body,pin,command("History",v->history(f.key)));add(body,alarm);add(body,permission);
        add(body,annotateButton);
        add(panel,body);
        annotateButton.setOnClickListener(v->annotate(f,sheet));
        close.setOnClickListener(v->sheet.dialog.dismiss());
        return panel;
    }
    private final Set<Button> permissionButtons=Collections.newSetFromMap(new WeakHashMap<Button,Boolean>());
    private static final String POST_NOTIFICATIONS="android.permission.POST_NOTIFICATIONS";
    private boolean requestable(){
        return Build.VERSION.SDK_INT>=33&&checkSelfPermission(POST_NOTIFICATIONS)!=0&&
            (!prefs.getBoolean("notificationAsked",false)||shouldShowRequestPermissionRationale(POST_NOTIFICATIONS));
    }
    private void requestAlerts(){
        prefs.edit().putBoolean("notificationAsked",true).apply();
        requestPermissions(new String[]{POST_NOTIFICATIONS},85);
    }
    private void notificationSettings(){
        if(requestable()){requestAlerts();return;}
        WatchJob.Permission permission=WatchJob.permission(this);
        if(Build.VERSION.SDK_INT>=26){
            WatchJob.ensureChannel(this);
            boolean app=permission==WatchJob.Permission.APP_OFF;
            Intent settings=new Intent(app?android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS:
                android.provider.Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE,getPackageName());
            if(!app)settings.putExtra(android.provider.Settings.EXTRA_CHANNEL_ID,WatchJob.CHANNEL);
            try{startActivity(settings);return;}catch(ActivityNotFoundException ignored){}
        }
        try{startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            android.net.Uri.parse("package:"+getPackageName())));}
        catch(ActivityNotFoundException unavailable){message("Data unavailable");}
    }
    private void updatePermissions(){
        WatchJob.Permission state=WatchJob.permission(this);
        boolean enabled=state==WatchJob.Permission.ALLOWED;
        String title=tr(enabled?"Notifications on":state==WatchJob.Permission.CHANNEL_OFF?"Flight alerts blocked":"Notifications off");
        String label=title+" · "+tr(requestable()?"Enable notifications":"Notification settings");
        for(Button b:permissionButtons){
            b.setText(label);
            b.setTextColor(enabled?departureColor:dark?0xffffcf71:0xff864300);
        }
    }
    private Button permissionButton(){
        Button b=command("",v->notificationSettings());
        permissionButtons.add(b);updatePermissions();return b;
    }
    private void togglePin(Flight f){
            boolean adding=pins.add(f.key);
            SharedPreferences.Editor edit=prefs.edit();
            String key="pin."+f.key;
            if(adding){
                edit.putLong(key+".until",Math.max(f.scheduled,f.estimated==null?0:f.estimated)+86400000L).putString(key,WatchJob.signature(f)).putLong(key+".at",System.currentTimeMillis());
                if(requestable()&&!prefs.getBoolean("notificationAsked",false))requestAlerts();
                else if(WatchJob.permission(this)!=WatchJob.Permission.ALLOWED)message("Alerts in app only");
            }else{
                pins.remove(f.key);
                edit.remove(key).remove(key+".at").remove(key+".until");
                ((NotificationManager)getSystemService(NOTIFICATION_SERVICE)).cancel(f.key,1);
            }
            edit.putStringSet("pins",new HashSet<>(pins)).apply();
            WatchJob.schedule(this);
        render();
    }
    static final class Snapshot{
        Snapshot(FlightLogic.Window w,Snapshot a,Snapshot b){
            key=w.key();fetched=Math.min(a.fetched,b.fetched);
            Map<String,Flight> unique=new LinkedHashMap<>();
            for(Snapshot s:a.fetched<=b.fetched?new Snapshot[]{a,b}:new Snapshot[]{b,a})
                for(Flight f:s.flights)unique.put(f.key,f);
            flights.addAll(unique.values());Collections.sort(flights,(x,y)->Long.compare(x.scheduled,y.scheduled));
            int arrivals=0;for(Flight f:flights)if(f.arrival)arrivals++;
            arr=arrivals;dep=flights.size()-arr;duplicates=a.flights.size()+b.flights.size()-flights.size();badTimes=a.badTimes+b.badTimes;
        }
        final String key;final long fetched;final ArrayList<Flight> flights=new ArrayList<>();final int arr,dep,duplicates,badTimes;
        Snapshot(FlightLogic.Window w,JSONObject a,JSONObject d,long t)throws Exception{key=w.key();fetched=t;TavApi.validate(a,"ARR",w);TavApi.validate(d,"DEP",w);JSONArray ar=a.getJSONArray("flights"),de=d.getJSONArray("flights");arr=ar.length();dep=de.length();Map<String,Flight> m=new LinkedHashMap<>();int bad=0;for(JSONArray rows:new JSONArray[]{ar,de})for(int i=0;i<rows.length();i++){Flight f=new Flight(rows.getJSONObject(i));if(f.badOptionalTime)bad++;if(!m.containsKey(f.key))m.put(f.key,f);}duplicates=arr+dep-m.size();badTimes=bad;flights.addAll(m.values());Collections.sort(flights,(x,y)->Long.compare(x.scheduled,y.scheduled));}
    }
    static Snapshot readCache(Context context,FlightLogic.Window w){try{SharedPreferences cache=context.getSharedPreferences("native_range_v4",0);JSONObject obj=new JSONObject(cache.getString(w.key(),""));return new Snapshot(w,obj.getJSONObject("arr"),obj.getJSONObject("dep"),obj.getLong("fetched"));}catch(Exception e){return null;}}
    static synchronized void saveCache(Context context,FlightLogic.Window w,JSONObject a,JSONObject d,long t)throws JSONException{
        SharedPreferences cache=context.getSharedPreferences("native_range_v4",0);
        if(cacheTime(cache,w.key())>t)return;
        SharedPreferences.Editor ed=cache.edit().putString(w.key(),new JSONObject().put("arr",a).put("dep",d).put("fetched",t).toString());ArrayList<String> keys=new ArrayList<>(cache.getAll().keySet());keys.remove(w.key());Collections.sort(keys,(x,y)->Long.compare(cacheTime(cache,y),cacheTime(cache,x)));for(int i=3;i<keys.size();i++)ed.remove(keys.get(i));ed.apply();}
    private static long cacheTime(SharedPreferences cache,String key){try{return new JSONObject(cache.getString(key,"")).getLong("fetched");}catch(Exception e){return 0;}}
    private Snapshot load(FlightLogic.Window w)throws Exception{
        Future<JSONObject> ar=network.submit(()->TavApi.fetch("ARR",w)),de=network.submit(()->TavApi.fetch("DEP",w));
        try{
            JSONObject a=ar.get(),d=de.get();long t=System.currentTimeMillis();
            Snapshot s=new Snapshot(w,a,d,t);
            if(s.flights.isEmpty()){
                Snapshot previous=readCache(this,w);
                if(previous!=null&&!previous.flights.isEmpty())throw new java.io.IOException(tr("No flights published"));
            }
            saveCache(this,w,a,d,t);DutyData.archive(prefs,s,w);return s;
        }finally{ar.cancel(true);de.cancel(true);}
    }
    private void refresh(){
        int id=++generation;long now=System.currentTimeMillis();
        lastTry=now;offline=disconnected();
        boolean localOnly=offline;
        FlightLogic.Window w=range(now),one=handover?Board.duty(prefs,w.date):w,two=handover?Board.duty(prefs,w.date+FlightLogic.DAY):null;
        busy=!localOnly;error="";requested=w.key();
        if(snapshot!=null&&!snapshot.key.equals(w.key())){snapshot=null;changed.clear();}
        render();
        coordinator.execute(()->{
            if(id!=generation)return;
            Snapshot a=readCache(this,one),b=two==null?null:readCache(this,two);
            Snapshot cached=two==null?a:a!=null&&b!=null?new Snapshot(w,a,b):null;
            if(cached!=null)handler.post(()->{
                if(id==generation&&(snapshot==null||cached.fetched>snapshot.fetched)){snapshot=cached;render();}
            });
            if(localOnly)return;
            try{
                Snapshot first=load(one),s=two==null?first:new Snapshot(w,first,load(two));
                if(id!=generation)return;
                String alerts=WatchJob.inspect(this,s);
                handler.post(()->{
                    if(id!=generation)return;
                    highlight(snapshot,s);snapshot=s;busy=false;error="";
                    if(!alerts.isEmpty())Toast.makeText(this,alerts,Toast.LENGTH_LONG).show();
                    if(first.key.equals(WatchJob.window(prefs,System.currentTimeMillis(),false).key()))ShiftWidget.draw(this,first);
                    render();
                });
            }catch(Exception ex){
                Throwable cause=ex.getCause()==null?ex:ex.getCause();
                String message=cause.getClass().getSimpleName()+": "+String.valueOf(cause.getMessage());
                handler.post(()->{if(id!=generation)return;busy=false;error=message;if(snapshot==null)snapshot=cached;render();});
            }
        });
    }
    private boolean match(String s,String q){return s.toLowerCase(Locale.ROOT).contains(q.toLowerCase(Locale.ROOT));}
    private void render(){if(window==null)return;if(touching){pendingRender=true;return;}long now=System.currentTimeMillis();FlightLogic.Window w=range(now);window.setText(time(w.start)+" → "+time(w.end)+(handover||calendarDate!=0?" · "+sectorName(w.date)+(handover?" → "+sectorName(w.date+FlightLogic.DAY):""):"")+" ▾");
        window.setContentDescription(tr("Duty calendar")+" · "+dutyLabel(w.date));
        long current=FlightLogic.dutyDate(now);
        ((TextView)periods.getChildAt(0)).setText(tr("On duty")+" · "+sectorName(current));
        ((TextView)periods.getChildAt(1)).setText(tr("Incoming")+" · "+sectorName(current+FlightLogic.DAY));
        if(calendarDate!=0)periods.clearCheck();else periods.check(next?1002:1001);
        progress.setVisibility(busy?View.VISIBLE:View.INVISIBLE);refresh.setEnabled(!busy);refresh.setAlpha(busy?0.45f:1f);boolean hasFilter=!airline.isEmpty()||!route.isEmpty()||!flight.isEmpty();filter.setImageDrawable(icon(hasFilter?"settings_active":"settings",hasFilter?0xffffdc85:Color.WHITE,24));filter.setContentDescription(hasFilter?tr("Options — filters active"):tr("Options"));if(Build.VERSION.SDK_INT>=26)filter.setTooltipText(filter.getContentDescription());

        periods.setVisibility(handover?View.GONE:View.VISIBLE);
        combined.setText(tr(handover?"1 duty":"2 duties"));
        combined.setContentDescription(tr(handover?"Single duty":"Two-duty timeline"));
        sharedOnly.setVisibility(handover?View.VISIBLE:View.GONE);
        sharedOnly.setText((shared?"✓ ":"")+tr("Shared only"));
        sharedOnly.setContentDescription(tr("Shared flights only"));
        sharedOnly.setSelected(shared);
        boolean activity=prefs.getBoolean("activity",true);
        sort.setText("↕ "+tr(activity?"Activity":"Schedule"));
        sort.setContentDescription(tr(activity?"Passenger activity":"Scheduled time"));
        inbox.setText(tr("Changes")+" · "+Journal.unread(this));
        String label=slotStart!=0?time(slotStart)+" → "+clock(slotEnd):!badgeFilter.isEmpty()?badgeFilter:preset!=null?tr(preset.optString(0)):query;
        clearBadge.setVisibility(label.isEmpty()?View.GONE:View.VISIBLE);clearBadge.setText(label);
        workload.clear();common.clear();secondOnly.clear();
        pinned.setText((onlyPins?"★ ":"☆ ")+tr("Pinned"));
        pinned.setSelected(onlyPins);
        groupButton.setText((grouped?"✓ ":"")+tr("By hour"));
        groupButton.setContentDescription(tr("Group by hour"));
        groupButton.setSelected(grouped);
        outlook.setEnabled(snapshot!=null);
        outlook.setText(tr("Outlook"));
        FlightLogic.Outlook plan=new FlightLogic.Outlook(prefs.getInt("arrival",30));
        ArrayList<Flight> visible=new ArrayList<>();if(snapshot==null||!snapshot.key.equals(w.key())){stats.show(null);arrStats.show(null);depStats.show(null);String[] labels={"counted","completed","cancelled","diverted"};for(int i=0;i<totals.length;i++)totals[i].setText("— "+tr(labels[i]));
            int c=busy?arrivalColor:0xffd84a4a;
            styleBadge(sync,busy?"refresh":"warning",c);sync.setMinHeight(dp(26));
            sync.setText(offline?tr("Offline"):busy?tr("Syncing"):error.isEmpty()?tr("No data"):tr("Retry"));
            sync.setContentDescription(sync.getText());
            listTitle.setText(tr(offline?"No schedule saved for this duty":busy?"Flights":"Refresh failed"));mini.setText(tr("Flights"));displayed=visible;adapter.update(visible);return;}
        FlightLogic.Counts counts=new FlightLogic.Counts(),arr=new FlightLogic.Counts(),dep=new FlightLogic.Counts();
        FlightLogic.Window one=handover?Board.duty(prefs,w.date):w,two=handover?Board.duty(prefs,w.date+FlightLogic.DAY):null;
        int published=0;
        Map<Long,FlightLogic.Window> byLead=new HashMap<>();
        for(Flight f:snapshot.flights){
            boolean first=Board.includes(prefs,one,f),second=two!=null&&Board.includes(prefs,two,f);
            if(!first&&!second)continue;
            published++;
            if(first&&second)common.add(f.key);else if(second)secondOnly.add(f.key);
            FlightLogic.Status s=f.status(now);counts.add(s.state);(f.arrival?arr:dep).add(s.state);
            if(shared&&!(first&&second)||!matches(f,now)||(direction==1&&!f.arrival)||(direction==2&&f.arrival)||
               (!match(f.airline,airline)&&!match(f.number,airline))||(!match(f.route,route)&&!match(f.city,route)&&!match(f.cityEn,route))||!match(f.number,flight))continue;
            workload.add(f);
            long offset=Board.lead(prefs,f);
            if(!byLead.containsKey(offset))byLead.put(offset,w.withLead(offset));
            if(f.actual==null)plan.add(byLead.get(offset),now,f.arrival,f.scheduled,f.estimated,s.state,"Proceed to gate".equals(s.phase));
            if(slotStart!=0){if(Board.overlap(prefs,f,slotStart,slotEnd,now))visible.add(f);continue;}
            if(!badgeFilter.isEmpty()){
                if(badgeFilter.equals(tr(f.arrival?"Arrivals":"Departures")+" · "+category(s.state)))visible.add(f);
            }else if(onlyPins?pins.contains(f.key):(!summary||preset!=null||!query.isEmpty())&&(showAll||s.state.isOpen()))visible.add(f);
        }
        if(published==0){
            stats.show(null);arrStats.show(null);depStats.show(null);
            String[] empty={"counted","completed","cancelled","diverted"};
            for(int i=0;i<totals.length;i++)totals[i].setText("— "+tr(empty[i]));
            outlook.setEnabled(false);mini.setText(tr("No flights published"));
            listTitle.setText(tr("No published flights for this duty"));
            sync.setText(offline?tr("Offline"):busy?tr("Syncing"):error.isEmpty()?reportTime():tr("Retry"));sync.setContentDescription(sync.getText());
            styleBadge(sync,busy?"refresh":"warning",muted);
            displayed=visible;adapter.update(visible);return;
        }
        showForecast(plan);
        stats.show(counts);arrStats.show(arr);depStats.show(dep);
        int[] values={counts.total(),counts.completed,counts.cancelled,counts.diverted};String[] labels={"counted","completed","cancelled","diverted"};for(int i=0;i<totals.length;i++)totals[i].setText(values[i]+" "+tr(labels[i]));
        boolean old=stale();
        styleBadge(sync,busy?"refresh":old?"warning":"check",busy?arrivalColor:old?0xffd18a25:departureColor);
        sync.setMinHeight(dp(26));
        sync.setText(offline?tr("Offline")+" "+reportTime():busy?tr("Syncing"):(old?tr("Saved")+" ":"")+reportTime());
        sync.setContentDescription(sync.getText()+" · "+tr("Last sync")+" "+time(snapshot.fetched));
        boolean narrowed=hasFilter||!label.isEmpty()||onlyPins||shared||direction!=0;
        String matches=tr("Matches")+" "+visible.size();
        mini.setText(tr("Arrivals")+" "+arr.remaining+" · "+tr("Departures")+" "+dep.remaining+" ▾");
        mini.setContentDescription(tr("Remaining")+" "+counts.remaining+" · "+mini.getText()+" · "+tr("Show counts"));
        listTitle.setText(!error.isEmpty()&&!offline?tr("Refresh failed")+" · "+matches:narrowed&&visible.isEmpty()?tr("No matching flights"):narrowed?matches:summary?tr("Summary only"):(showAll?tr("All flights"):tr("Active flights"))+" · "+visible.size());
        Collections.sort(visible,(a,b)->{
            int part=Boolean.compare(secondOnly.contains(a.key),secondOnly.contains(b.key));
            return part!=0?part:Long.compare(order(a),order(b));
        });displayed=visible;adapter.update(visible);
        if(routeSheet!=null)routeSheet.update(now);
    }
    private void resetList(){
        preset=null;query="";slotStart=0;badgeFilter="";onlyPins=false;folded.clear();
    }
    private String category(FlightLogic.State state){
        switch(state){
            case COUNTER_OPEN:return tr("Separate")+" · "+tr("Counter open");
            case BOARDING:return tr("Separate")+" · "+tr("Boarding");
            case LAST_CALL:return tr("Separate")+" · "+tr("Last call");
            case GATE_CLOSED:return tr("Excluded");
            case COMPLETED:return tr("Completed");
            case CANCELLED:return tr("Cancelled");
            case DIVERTED:return tr("Diverted");
            default:return tr("Remaining");
        }
    }
    private TextView changeNotice(String message){
        int color=dark?0xffffcf71:0xff945000;
        TextView note=text("",11,color,true);
        leading(note,"refresh",color,13);
        note.setCompoundDrawablePadding(dp(3));
        note.setPadding(0,dp(2),0,0);
        // Keep the original text for accessibility. Vector arrows do not depend
        // on the phone's fallback symbol font or its baseline.
        android.text.SpannableString line=new android.text.SpannableString(message);
        int side=Math.round(note.getTextSize()*1.15f);
        for(int i=message.indexOf('→');i!=-1;i=message.indexOf('→',i+1)){
            Drawable arrow=icon("transition",color,12);
            arrow.setBounds(0,0,side,side);
            int align=Build.VERSION.SDK_INT>=29?android.text.style.DynamicDrawableSpan.ALIGN_CENTER
                :android.text.style.DynamicDrawableSpan.ALIGN_BOTTOM;
            line.setSpan(new android.text.style.ImageSpan(arrow,align),i,i+1,android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        note.setText(line);
        note.setContentDescription(message);
        return note;
    }
    private void highlight(Snapshot old,Snapshot updated){
        changed.clear();
        if(old==null)return;
        Map<String,Flight> previous=new HashMap<>();
        for(Flight f:old.flights)previous.put(f.key,f);
        for(Flight f:updated.flights){
            Flight before=previous.get(f.key);
            if(before==null)continue;
            String diff=Journal.diff(Journal.values(before),Journal.values(f),15);
            if(!diff.isEmpty())changed.put(f.key,diff);
        }
    }
    private void showForecast(FlightLogic.Outlook plan){
        int[] n=plan.openings;
        outlook.setText(tr("Outlook")+" · "+n[0]+"/"+n[1]+"/"+n[2]);
        FlightLogic.Window period=range(System.currentTimeMillis());
        StringBuilder b=new StringBuilder(tr("Last opening (inclusive)")+" · "+time(period.lastOpening-60000));
        b.append("\n").append(tr("Counter openings within"));
        for(int i=0;i<3;i++)b.append("\n").append(30*(i+1)).append(" ").append(tr("min")).append(" · ").append(n[i]);
        long[] peak=plan.peak();
        b.append("\n\n").append(tr("Peak overlap")).append(" · ").append(peak[0]).append(" ").append(tr("Flights"));
        if(peak[0]>0)b.append("\n").append(time(peak[1])).append(" → ").append(time(peak[2]));
        b.append("\n").append(tr("Arrival window")).append(" · ").append(prefs.getInt("arrival",30)).append(" ").append(tr("min"));
        b.append("\n").append(tr("Check-in before departure (min)")).append(" · ").append(lead);
        b.append("\n\n").append(tr("Published schedule"));
        for(boolean arr:new boolean[]{true,false}){
            Long first=null,last=null;
            for(Flight f:snapshot.flights)if(f.arrival==arr){
                if(first==null)first=f.scheduled;
                last=f.scheduled;
            }
            b.append("\n").append(tr(arr?"Arrivals":"Departures")).append(" · ").append(time(first)).append(" → ").append(time(last));
        }
        forecast=b.toString();
    }
    private boolean handover,shared,touching,pendingRender,expanded;
    private String touchedKey;
    private final Set<String> common=new HashSet<>();
    private long slotStart,slotEnd;
    private JSONArray preset;
    private String query="";
    private TextView mini,jump,inbox,sort,combined,sharedOnly;
    private Flow strip;
    private LinearLayout summaryPanel,miniBar;
    private RadioGroup periods;
    private ArrayList<Flight> workload=new ArrayList<>(),displayed=new ArrayList<>();
    private long calendarDate,incomingDate;
    private final Set<String> secondOnly=new HashSet<>();
    private String sectorName(long day){return tr("Sector")+" "+Board.roster(prefs).at(day);}
    private String dutyLabel(long day){return sectorName(day)+" · "+time(day+FlightLogic.EXCHANGE);}
    private String marker(long day){return "##"+dutyLabel(day)+" → "+time(day+FlightLogic.DAY+FlightLogic.EXCHANGE);}
    private long baseDay(long now){
        long current=FlightLogic.dutyDate(now);
        if(next&&incomingDate!=current+FlightLogic.DAY){next=false;saveSettings();}
        return calendarDate!=0?calendarDate:current+(!handover&&next?FlightLogic.DAY:0);
    }
    private FlightLogic.Window range(long now){
        long d=baseDay(now);
        FlightLogic.Window first=Board.duty(prefs,d);
        return handover?first.through(Board.duty(prefs,d+FlightLogic.DAY)):first;
    }
    private void navigate(long date){
        calendarDate=date;handover=shared=false;resetList();list.setSelection(0);refresh();
    }
    private interface DatePicked {void accept(long date);}
    private void pickDate(long day,DatePicked result){
        Calendar c=Calendar.getInstance(FlightLogic.TZ);c.setTimeInMillis(day);
        new DatePickerDialog(this,(v,y,m,d)->{
            c.clear();c.set(y,m,d);result.accept(c.getTimeInMillis());
        },c.get(Calendar.YEAR),c.get(Calendar.MONTH),c.get(Calendar.DAY_OF_MONTH)).show();
    }
    private void calendar(){
        long today=FlightLogic.dutyDate(System.currentTimeMillis());
        long selected=range(System.currentTimeMillis()).date;
        long mine=Board.roster(prefs).next(today,prefs.getInt("mine",4));
        LinearLayout body=col();
        AlertDialog d=dialog("Duty calendar",body);
        add(body,text("On duty changes at 10:00. Incoming is the sector taking over at the next 10:00.",14,fg,false));
        FlightLogic.Window duty=Board.duty(prefs,selected);
        add(body,text(dutyLabel(selected)+" → "+time(duty.end),14,arrivalColor,true));
        add(body,text(tr("Last opening (inclusive)")+" · "+time(duty.lastOpening-60000),14,fg,true));
        add(body,command("Previous duty",v->{d.dismiss();navigate(selected-FlightLogic.DAY);}));
        add(body,command(tr("My next duty")+" · "+dutyLabel(mine),v->{d.dismiss();navigate(mine);}));
        add(body,command("Duty start date",v->pickDate(selected,t->{d.dismiss();navigate(t);})));
        add(body,command("Sector rotation",v->{d.dismiss();rotation();}));
    }
    private Button dateField(long[] dates,int index,String label){
        Button b=command(label,null);
        Runnable show=()->b.setText(tr(label)+" · "+FlightLogic.fmt(dates[index],"dd/MM/yyyy"));
        show.run();
        b.setOnClickListener(v->pickDate(dates[index],t->{dates[index]=t;show.run();}));
        return b;
    }
    private void rotation(){
        FlightLogic.Roster r=Board.roster(prefs);
        long today=FlightLogic.midnight(System.currentTimeMillis());
        long[] dates={r.anchor,r.first==0?today:r.first,r.last==0?today:r.last};
        LinearLayout box=col();String[] ids={"1","2","3","4"};
        add(box,text("My sector",14,fg,true));
        RadioGroup mine=segments(ids,null,1501,prefs.getInt("mine",4)-1);add(box,mine);
        add(box,dateField(dates,0,"Known duty date"));
        add(box,text("Sector starting that day",14,fg,true));
        RadioGroup start=segments(ids,null,1511,r.sector-1);add(box,start);
        add(box,text("Sector away",14,fg,true));
        RadioGroup away=segments(new String[]{"None","1","2","3","4"},null,1520,r.away);add(box,away);
        LinearLayout temporary=col();
        add(temporary,dateField(dates,1,"First day away"));add(temporary,dateField(dates,2,"Last day away"));
        add(temporary,text("The sector returns to rotation after the last day.",13,muted,false));add(box,temporary);
        temporary.setVisibility(r.away==0?View.GONE:View.VISIBLE);
        away.setOnCheckedChangeListener((g,id)->temporary.setVisibility(id==1520?View.GONE:View.VISIBLE));
        AlertDialog dialog=dialog("Sector rotation",box);
        add(box,command("Save",v->{
            int skip=away.getCheckedRadioButtonId()-1520;
            if(skip>0&&(dates[1]<=dates[0]||dates[2]<dates[1])){
                Toast.makeText(this,tr("Choose dates after the known duty, in order."),Toast.LENGTH_LONG).show();return;
            }
            prefs.edit().putLong("anchor",dates[0]).putLong("first",dates[1]).putLong("last",dates[2])
                .putInt("away",skip).putInt("sector",start.getCheckedRadioButtonId()-1510)
                .putInt("mine",mine.getCheckedRadioButtonId()-1500).apply();
            dialog.dismiss();render();ShiftWidget.draw(this,readCache(this,WatchJob.window(prefs,System.currentTimeMillis(),false)));
        }));
    }
    private long order(Flight f){return prefs.getBoolean("activity",true)?Board.activity(prefs,f):f.scheduled;}
    private String clock(long t){return FlightLogic.fmt(t,"HH:mm");}
    private Button command(String name,View.OnClickListener action){
        Button b=new Button(this);b.setText(tr(name));b.setAllCaps(false);b.setSingleLine(false);b.setEllipsize(null);b.setMinWidth(0);b.setOnClickListener(action);
        styleCommand(b);
        return b;
    }
    void styleCommand(Button b){
        b.setAllCaps(false);b.setSingleLine(false);b.setEllipsize(null);
        b.setMinHeight(dp(39));b.setMinimumHeight(dp(39));b.setMinWidth(0);b.setMinimumWidth(0);
        b.setTextColor(fg);b.setTextSize(13);b.setStateListAnimator(null);
        int fill=black?0xff142331:headerBg;
        b.setBackgroundTintList(null);
        b.setBackground(new android.graphics.drawable.InsetDrawable(
            new RippleDrawable(ColorStateList.valueOf(0x337f9fbd),shape(fill,dividerColor,6),null),
            0,dp(2),0,dp(2)));
        b.setPadding(dp(6),dp(5),dp(6),dp(5));
    }
    private AlertDialog dialog(String name,LinearLayout box){
        ScrollView sc=new ScrollView(this);pad(box,12);sc.addView(box);
        return surface(new AlertDialog.Builder(this).setTitle(tr(name)).setView(sc).setNegativeButton(tr("Close"),null).show());
    }
    private EditText field(LinearLayout box,String hint,String value,boolean numeric){
        EditText t=new EditText(this);t.setHint(tr(hint));t.setSingleLine();
        if(numeric)t.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        t.setText(value);add(box,t);return t;
    }
    private int number(EditText e){
        try{return Integer.parseInt(e.getText().toString());}catch(Exception ignored){return -1;}
    }
    private void annotate(Flight f,RouteSheet sheet){
        LinearLayout box=col();JSONObject current=DutyData.note(prefs,f);
        add(box,text("Flight notes",14,fg,true));
        EditText note=field(box,"Flight notes",current.optString("note"),false);
        note.setSingleLine(false);note.setMinLines(2);note.setMaxLines(6);
        note.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(1600)});
        add(box,text("Aircraft type",13,muted,true));
        EditText type=field(box,f.type,current.optString("type"),false);
        add(box,text("Registration",13,muted,true));
        EditText reg=field(box,f.reg,current.optString("reg"),false);
        add(box,text("Seats",13,muted,true));
        EditText seats=field(box,f.seats>0?""+f.seats:"",current.optInt("seats")>0?current.optString("seats"):"",true);
        for(EditText input:new EditText[]{type,reg})input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(32)});
        add(box,text("Local entries override available aircraft data. Leave blank to reset.",13,muted,false));
        AlertDialog d=dialog(f.number,box);
        add(box,command("Save",v->{
            int n=number(seats);
            if(seats.length()>0&&(n<1||n>1000)){seats.setError("1–1000");return;}
            try{
                JSONObject obj=new JSONObject().put("note",note.getText().toString().trim()).put("type",type.getText().toString().trim())
                    .put("reg",reg.getText().toString().trim()).put("seats",Math.max(0,n));
                SharedPreferences.Editor ed=prefs.edit();
                if(n<=0&&obj.getString("note").isEmpty()&&obj.getString("type").isEmpty()&&obj.getString("reg").isEmpty())ed.remove("note."+f.key);
                else ed.putString("note."+f.key,obj.toString());
                ed.apply();d.dismiss();sheet.bind(sheet.current);
            }catch(JSONException ex){message("Error");}
        }));
    }
    private void message(String label){Toast.makeText(this,tr(label),Toast.LENGTH_LONG).show();}
    private EditText numberField(LinearLayout box,String label,String key,int defaultValue){
        add(box,text(label,13,fg,true));return field(box,"",""+prefs.getInt(key,defaultValue),true);
    }
    private boolean valid(EditText input,int low,int high){
        int n=number(input);
        if(n>=low&&n<=high)return true;
        input.requestFocus();input.setError(low+"–"+high);return false;
    }
    private void alertsSetup(){
        LinearLayout box=col();
        add(box,permissionButton());
        add(box,text("Save pins and view changes even with notifications off.",13,muted,false));
        EditText every=numberField(box,"Refresh interval (min)","refreshMin",2);
        EditText job=numberField(box,"Background interval (min)","jobMin",15);
        int[] times={prefs.getInt("muteFrom",0),prefs.getInt("muteTo",0)};
        pair(box,clockPicker("Quiet from",times,0),clockPicker("Quiet until",times,1));
        add(box,text("Equal times disable quiet hours. Changes are still recorded.",13,muted,false));
        if(Build.VERSION.SDK_INT<26)add(box,command("Notification sound",v->{
            try{
                startActivityForResult(new Intent(android.media.RingtoneManager.ACTION_RINGTONE_PICKER)
                    .putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_TYPE,android.media.RingtoneManager.TYPE_NOTIFICATION),603);
            }catch(ActivityNotFoundException ex){message("Data unavailable");}
        }));
        AlertDialog d=dialog("Refresh and alerts",box);
        add(box,command("Save",v->{
            if(!valid(every,1,60)||!valid(job,15,1440))return;
            prefs.edit().putInt("refreshMin",number(every)).putInt("jobMin",number(job))
               .putInt("muteFrom",times[0]).putInt("muteTo",times[1]).apply();
            WatchJob.schedule(this);d.dismiss();
        }));
    }
    private void storageSetup(){
        LinearLayout box=col();
        EditText arrival=numberField(box,"Arrival activity (min)","arrival",30);
        EditText load=numberField(box,"Assumed occupancy (%)","load",80);
        EditText keep=numberField(box,"Read history retention (days, 0 keeps all)","retention",0);
        AlertDialog d=dialog("Settings and data",box);
        add(box,command("Save",v->{
            if(!valid(arrival,1,240)||!valid(load,1,100)||!valid(keep,0,3650))return;
            prefs.edit().putInt("arrival",number(arrival)).putInt("load",number(load)).putInt("retention",number(keep)).apply();
            Journal.prune(this,false);render();d.dismiss();
        }));
        add(box,command("Clear history",v->surface(new AlertDialog.Builder(this)
            .setMessage(tr("Delete all changes on this device, including unread changes?"))
            .setPositiveButton(tr("Clear history"),(dd,i)->{Journal.prune(this,true);render();})
            .setNegativeButton(tr("Cancel"),null).show())));
        add(box,command("Export settings",v->{
            try{saveFile("TBS-settings.json","application/json",DutyData.config(prefs));}
            catch(JSONException ex){message("Error");}
        }));
        add(box,command("Import settings",v->{
            try{startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE),602);}
            catch(ActivityNotFoundException ex){message("Data unavailable");}
        }));
    }
    private void reportView(){
        LinearLayout box=col();
        AlertDialog d=dialog("Handover report",box);
        FlightLogic.Window active=range(System.currentTimeMillis()),w=Board.duty(prefs,active.date);
        FlightLogic.Window two=handover?Board.duty(prefs,active.date+FlightLogic.DAY):null;
        DutyData.Report report=snapshot==null||!snapshot.key.equals(active.key())?null:
            new DutyData.Report(prefs,snapshot.flights,w,two,snapshot.fetched);
        if(report==null||report.grid.size()<=1)add(box,text("Data unavailable",14,muted,false));
        else{
            add(box,text("Report includes the whole duty, regardless of filters.",13,muted,false));
            TextView lines=text(TextUtils.join("\n",report.lines),14,fg,false);
            lines.setTextIsSelectable(true);pad(lines,6);add(box,lines);
            pair(box,command("CSV",v->saveFile(report.name+".csv","text/csv",report.export(0))),
                     command("Excel XML",v->saveFile(report.name+".xml","application/xml",report.export(1))));
            add(box,command("Print / PDF",v->print(report)));
        }
        add(box,text("Saved reports",15,arrivalColor,true));
        JSONArray saved=Board.array(prefs.getString("reports","[]"));
        if(saved.length()==0)add(box,text("No saved reports",13,muted,false));
        for(int i=0;i<saved.length();i++){
            JSONArray item=saved.optJSONArray(i);
            long date=item.optLong(0);
            add(box,command(sectorName(date)+" · "+FlightLogic.fmt(date,"dd.MM.yyyy")+" · "+tr("Counted")+" "+item.optInt(4)
                +"\n"+tr("Projected peak")+" "+item.optInt(2)+(item.optLong(3)==0?"":" · "+time(item.optLong(3)))+
                " · "+tr("Last observation")+" "+time(item.optLong(1)),v->{d.dismiss();navigate(date);}));
        }
    }
    private android.webkit.WebView printing;
    private void print(DutyData.Report report){
        if(printing!=null)printing.destroy();
        printing=new android.webkit.WebView(this);
        printing.getSettings().setBlockNetworkLoads(true);
        printing.getSettings().setAllowFileAccess(false);
        printing.getSettings().setAllowContentAccess(false);
        printing.setWebViewClient(new android.webkit.WebViewClient(){
            @Override public void onPageFinished(android.webkit.WebView view,String url){
                if(view!=printing||isFinishing())return;
                android.print.PrintManager manager=(android.print.PrintManager)getSystemService(PRINT_SERVICE);
                if(manager==null){message("Data unavailable");return;}
                manager.print(report.name,view.createPrintDocumentAdapter(report.name),
                    new android.print.PrintAttributes.Builder().setMediaSize(android.print.PrintAttributes.MediaSize.ISO_A4.asLandscape()).build());
            }
        });
        printing.loadDataWithBaseURL(null,report.export(2),"text/html","UTF-8",null);
    }
    private String pendingFile;
    private void saveFile(String name,String mime,String data){
        pendingFile=data;
        try{startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType(mime).putExtra(Intent.EXTRA_TITLE,name),601);}
        catch(ActivityNotFoundException ex){pendingFile=null;message("Data unavailable");}
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==603&&result==RESULT_OK&&data!=null){
            android.net.Uri sound=data.getParcelableExtra(android.media.RingtoneManager.EXTRA_RINGTONE_PICKED_URI);
            prefs.edit().putString("sound",sound==null?"":sound.toString()).apply();return;
        }
        if(request!=601&&request!=602)return;
        String payload=pendingFile;pendingFile=null;
        if(result!=RESULT_OK||data==null||data.getData()==null)return;
        android.net.Uri uri=data.getData();
        if(!"content".equals(uri.getScheme())){message("Error");return;}
        coordinator.execute(()->{
            try{
                if(request==601){
                    if(payload==null)throw new java.io.IOException();
                    try(java.io.OutputStream out=getContentResolver().openOutputStream(uri,"wt")){
                        out.write(payload.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    }
                    handler.post(()->message("Saved"));return;
                }
                java.io.ByteArrayOutputStream bytes=new java.io.ByteArrayOutputStream();
                try(java.io.InputStream in=getContentResolver().openInputStream(uri)){
                    byte[] buf=new byte[4096];int n;
                    while((n=in.read(buf))!=-1){
                        if(bytes.size()+n>65536)throw new java.io.IOException();bytes.write(buf,0,n);
                    }
                }
                SharedPreferences.Editor edit=DutyData.validate(prefs,bytes.toString("UTF-8"));
                handler.post(()->{
                    if(isDestroyed()||isFinishing())return;
                    surface(new AlertDialog.Builder(this).setMessage(tr("Replace board and rotation settings on this device?"))
                        .setPositiveButton(tr("Import settings"),(d,i)->{edit.apply();Journal.prune(this,false);recreate();})
                        .setNegativeButton(tr("Cancel"),null).show());
                });
            }catch(Exception ex){handler.post(()->message(request==602?"Invalid settings file":"Error"));}
        });
    }
    private void leads(){
        LinearLayout box=col();
        add(box,text("Destination overrides airline, then the default applies.",14,fg,false));
        Set<String> keys=new TreeSet<>(prefs.getStringSet("rules",Collections.emptySet()));
        AlertDialog d=dialog("Airline and destination rules",box);
        for(String k:keys)add(box,command(tr(k.startsWith("D:")?"Destination":"Airline")+" · "+k.substring(2)+" · "+prefs.getInt(k,lead)+" "+tr("min")+" ×",v->{
            keys.remove(k);prefs.edit().remove(k).putStringSet("rules",keys).apply();d.dismiss();refresh();leads();
        }));
        RadioGroup type=segments(new String[]{"Destination","Airline"},null,1300,0);add(box,type);
        EditText code=field(box,"SHJ / G9","",false);
        add(box,text("Check-in before departure (min)",13,muted,true));
        EditText minutes=field(box,"min",""+lead,true);
        add(box,command("Add",v->{
            boolean dest=type.getCheckedRadioButtonId()==1300;
            String s=code.getText().toString().trim().toUpperCase(Locale.ROOT);
            int n=number(minutes);
            if(!s.matches(dest?"[A-Z]{3}":"[A-Z0-9]{2}")||n<15||n>360){code.setError(tr("Invalid code or minutes"));return;}
            String key=(dest?"D:":"A:")+s;
            keys.add(key);prefs.edit().putStringSet("rules",keys).putInt(key,n).apply();
            d.dismiss();refresh();leads();
        }));
    }
    private void history(String key){history(key,key!=null);}
    private void history(String key,boolean all){
        LinearLayout box=col();
        JSONArray events=Journal.events(this);
        AlertDialog d=dialog(key==null?"Changes":"History",box);
        if(key==null)add(box,command(all?"Unread":"History",v->{d.dismiss();history(null,!all);}));
        int found=0;
        if(Journal.unread(this)>0)add(box,command("Mark all read",v->{
            Journal.read(this,key,-1);d.dismiss();render();history(key,all);
        }));
        for(int i=events.length()-1;i>=0;i--){
            final int index=i;
            JSONArray e=events.optJSONArray(i);
            if(!all&&e.optBoolean(5)||key!=null&&!key.equals(e.optString(0)))continue;
            found++;
            TextView title=text(e.optString(1)+" · "+tr(e.optString(0).startsWith("ARR|")?"Arrival":"Departure")+" · "+time(e.optLong(2)),14,arrivalColor,true);pad(title,5);add(box,title);
            add(box,text(Journal.diff(e.optJSONArray(3),e.optJSONArray(4),15),14,fg,false));
            if(!e.optBoolean(5))add(box,command("Mark read",v->{
                Journal.read(this,key,index);d.dismiss();render();history(key,all);
            }));
        }
        if(found==0)add(box,text("No changes",15,muted,false));
    }
    private void alerts(Flight f){
        LinearLayout box=col();int mask=prefs.getInt("mask."+f.key,7);
        CheckBox gate=check("Gate",(mask&1)!=0),status=check("Status",(mask&2)!=0),times=check("Time",(mask&4)!=0);
        add(box,permissionButton());
        add(box,gate);add(box,status);add(box,times);
        add(box,text("Minimum estimate delay (min)",14,fg,true));
        EditText delay=field(box,"min",""+prefs.getInt("delay."+f.key,0),true);
        EditText actual=numberField(box,"Minimum actual delay (min)","actualDelay."+f.key,prefs.getInt("delay."+f.key,0));
        add(box,text("0 for any time change",13,muted,false));
        AlertDialog d=dialog("Alerts",box);
        add(box,command("Save",v->{
            int n=number(delay);if(n<0||n>1440){delay.setError("0–1440");return;}
            if(!valid(actual,0,1440))return;
            int bits=(gate.isChecked()?1:0)|(status.isChecked()?2:0)|(times.isChecked()?4:0);
            prefs.edit().putInt("mask."+f.key,bits).putInt("delay."+f.key,n).putInt("actualDelay."+f.key,number(actual)).apply();d.dismiss();
        }));
    }
    private void quick(Flight f){
        String[] choices={tr(pins.contains(f.key)?"Unpin flight":"Pin flight"),tr("Copy number"),tr("Share")};
        surface(new AlertDialog.Builder(this).setTitle(f.number).setItems(choices,(d,i)->{
            if(i==0)togglePin(f);
            else if(i==1){
                ((ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("TBS",f.number));
                Toast.makeText(this,tr("Copied"),Toast.LENGTH_SHORT).show();
            }else{
                String msg=f.number+" · "+(f.arrival?f.route+" → TBS":"TBS → "+f.route)+" · "+time(f.scheduled)
                    +(f.estimated==null?"":" · "+tr("Estimated")+" "+time(f.estimated));
                startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,msg),tr("Share")));
            }
        }).show());
    }
    private boolean matches(Flight f,long now){
        String hay=f.number+" "+f.airline+" "+f.route+" "+f.city+" "+f.cityEn;
        if(!match(hay,query))return false;
        if(preset==null)return true;
        int dir=preset.optInt(1),due=preset.optInt(3);
        return (dir==0||dir==(f.arrival?1:2))&&(!preset.optBoolean(2)||f.status(now).delayed||Board.eta(f)>f.scheduled)
            &&(due==0||Board.eta(f)>=now&&Board.eta(f)<=now+due*60000L)&&match(hay,preset.optString(4));
    }
    private void choose(JSONArray p){
        directions.check(1010);resetList();preset=p;render();list.setSelection(0);
    }
    private void filterEditor(){
        LinearLayout box=col();
        AlertDialog d=dialog("Filters",box);
        for(JSONArray p:new JSONArray[]{new JSONArray().put("Delayed departures").put(2).put(true).put(0).put(""),
              new JSONArray().put("Arrivals within 45 min").put(1).put(false).put(45).put("")})
            add(box,command(p.optString(0),v->{d.dismiss();choose(p);}));
        JSONArray saved=Board.array(prefs.getString("filters","[]"));
        for(int i=0;i<saved.length();i++){
            final int index=i;
            add(box,command(tr("Remove")+" · "+saved.optJSONArray(i).optString(0),v->{
                saved.remove(index);prefs.edit().putString("filters",saved.toString()).apply();
                d.dismiss();resetList();toolbar();render();filterEditor();
            }));
        }
        EditText name=field(box,"Name","",false),q=field(box,"Find flights",query,false);
        RadioGroup dir=segments(new String[]{"Both","Arrivals","Departures"},null,1400,direction);add(box,dir);
        CheckBox late=check("Delayed only",false);add(box,late);
        add(box,text("Due within (min)",13,fg,true));EditText due=field(box,"min","0",true);
        add(box,command("Find flights",v->{
            int n=number(due);if(n<0||n>1440){due.setError("0–1440");return;}
            String value=q.getText().toString().trim();
            d.dismiss();choose(new JSONArray().put(value.isEmpty()?"Filters":value).put(dir.getCheckedRadioButtonId()-1400).put(late.isChecked()).put(n).put(value));
            query=value;
        }));
        add(box,command("Save filter",v->{
            String label=name.getText().toString().trim();
            if(label.isEmpty()){name.setError(tr("Name"));return;}
            int n=number(due);if(n<0||n>1440){due.setError("0–1440");return;}
            JSONArray p=new JSONArray().put(label).put(dir.getCheckedRadioButtonId()-1400).put(late.isChecked()).put(n).put(q.getText().toString().trim());
            saved.put(p);prefs.edit().putString("filters",saved.toString()).apply();
            d.dismiss();toolbar();choose(p);
        }));
    }
    // Fit whole actions to the measured text. Saved filters, Georgian and large
    // fonts can add lines without hiding actions behind a horizontal gesture.
    private final class Flow extends ViewGroup {
        final int gap;
        Flow(){this(0);}
        Flow(int gap){super(MainActivity.this);this.gap=dp(gap);}
        private final ArrayList<android.graphics.Rect> cells=new ArrayList<>();
        @Override protected void onMeasure(int widthSpec,int heightSpec){
            int width=MeasureSpec.getSize(widthSpec),count=getChildCount();
            while(cells.size()<count)cells.add(new android.graphics.Rect());
            int y=0;
            for(int start=0;start<count;){
                int end=start,used=0,height=0,visible=0;
                while(end<count){
                    View child=getChildAt(end);
                    if(child.getVisibility()!=GONE){
                        child.measure(MeasureSpec.makeMeasureSpec(width,MeasureSpec.AT_MOST),
                                      MeasureSpec.makeMeasureSpec(0,MeasureSpec.UNSPECIFIED));
                        int wanted=child.getMeasuredWidth()+(visible>0?gap:0);
                        if(visible>0&&used+wanted>width)break;
                        used+=wanted;visible++;
                        height=Math.max(height,child.getMeasuredHeight());
                    }
                    end++;
                }
                int x=0,space=width-used;
                for(int i=start;i<end;i++){
                    View child=getChildAt(i);
                    if(child.getVisibility()==GONE)continue;
                    int extra=gap==0?space/visible:0,w=child.getMeasuredWidth()+extra;
                    visible--;
                    space-=extra;
                    child.measure(MeasureSpec.makeMeasureSpec(w,MeasureSpec.EXACTLY),
                                  MeasureSpec.makeMeasureSpec(height,MeasureSpec.EXACTLY));
                    cells.get(i).set(x,y,x+w,y+height);x+=w+gap;
                }
                start=end;y+=height+(end<count?gap:0);
            }
            setMeasuredDimension(width,resolveSize(y,heightSpec));
        }
        @Override protected void onLayout(boolean changed,int left,int top,int right,int bottom){
            for(int i=0;i<getChildCount();i++){
                View child=getChildAt(i);
                if(child.getVisibility()==GONE)continue;
                android.graphics.Rect cell=cells.get(i);
                child.layout(cell.left,cell.top,cell.right,cell.bottom);
            }
        }
    }
    private TextView tool(String label,View.OnClickListener action){
        TextView b=text(label,12,arrivalColor,true);
        b.setGravity(Gravity.CENTER);b.setMinHeight(dp(sizeFor(30,34,39)));b.setMinWidth(dp(48));
        b.setPadding(dp(5),dp(3),dp(5),dp(3));
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x337f9fbd),null,shape(Color.WHITE,0,5)));
        b.setOnClickListener(action);strip.addView(b);return b;
    }
    private void toolbar(){
        strip.removeAllViews();
        combined=tool("Two-duty timeline",v->{handover=!handover;shared=false;resetList();refresh();});
        sharedOnly=tool("Shared flights only",v->{shared=!shared;resetList();render();});
        sort=tool("Activity",v->{prefs.edit().putBoolean("activity",!prefs.getBoolean("activity",true)).apply();folded.clear();render();});
        inbox=tool("Changes",v->history(null));tool("Filters",v->filterEditor());tool("Report",v->reportView());
        JSONArray saved=Board.array(prefs.getString("filters","[]"));
        for(int i=0;i<saved.length();i++){
            JSONArray p=saved.optJSONArray(i);tool("★ "+p.optString(0),v->choose(p));
        }
    }
    private void chart(){
        LinearLayout box=col();add(box,text(forecast,14,fg,false));
        TextView title=text("Workload by half hour",15,arrivalColor,true);pad(title,6);add(box,title);
        AlertDialog d=dialog("Outlook",box);
        long now=System.currentTimeMillis();FlightLogic.Window w=range(now);
        long begin=Math.max(now,Math.min(w.handling,w.start)),half=1800000;
        ArrayList<ProgressBar> bars=new ArrayList<>();int max=1;
        for(long t=begin/half*half;t<w.end;t+=half){
            long a=Math.max(t,begin),b=Math.min(t+half,w.end);
            int n=0;for(Flight f:workload)if(Board.overlap(prefs,f,a,b,now))n++;
            LinearLayout line=row();pad(line,7);line.addView(text(time(a)+"  ",13,fg,true));
            ProgressBar bar=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
            max=Math.max(n,max);bars.add(bar);bar.setMax(Math.max(n,1));bar.setProgress(n);weighted(line,bar);
            line.addView(text("  "+n,14,fg,true));add(box,line);
            if(n>0)line.setOnClickListener(v->{slotStart=a;slotEnd=b;onlyPins=false;badgeFilter="";folded.clear();d.dismiss();render();list.setSelection(0);});
        }
        for(ProgressBar b:bars)b.setMax(max);
    }
    private void jumpNow(){
        Flight best=null;long distance=Long.MAX_VALUE,now=System.currentTimeMillis();
        for(Flight f:displayed)if(Math.abs(order(f)-now)<distance){best=f;distance=Math.abs(order(f)-now);}
        if(best==null)return;
        folded.remove((secondOnly.contains(best.key)?"1":"0")+FlightLogic.fmt(order(best),"dd/MM HH:00"));adapter.update(displayed);
        list.setSelectionFromTop(1+adapter.rows.indexOf(best),0);
    }
    private final class BoardList extends ListView {
        private float x,y;
        private boolean atTop,tracking;
        BoardList(){super(MainActivity.this);}
        @Override public boolean dispatchTouchEvent(MotionEvent e){
            int action=e.getActionMasked();
            if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL){
                if(pendingRender){
                    int pos=pointToPosition((int)e.getX(),(int)e.getY());
                    View hit=getChildAt(pos-getFirstVisiblePosition());
                    if(hit!=null&&hit.getTag() instanceof String)touchedKey=(String)hit.getTag();
                }
                touching=false;
                if(pendingRender){pendingRender=false;post(MainActivity.this::render);}
            }
            if(action==MotionEvent.ACTION_DOWN){
                touching=true;
                x=e.getX();y=e.getY();atTop=!canScrollVertically(-1);tracking=true;
            }
            if(action==MotionEvent.ACTION_POINTER_DOWN||action==MotionEvent.ACTION_CANCEL)tracking=false;
            if(tracking&&action==MotionEvent.ACTION_UP){
                tracking=false;
                float dx=e.getX()-x,dy=e.getY()-y;
                boolean swipe=Math.abs(dx)>dp(70)&&Math.abs(dx)>2*Math.abs(dy);
                boolean pull=atTop&&!busy&&dy>dp(85)&&dy>2*Math.abs(dx);
                if(swipe||pull){
                    MotionEvent cancel=MotionEvent.obtain(e);
                    cancel.setAction(MotionEvent.ACTION_CANCEL);
                    super.dispatchTouchEvent(cancel);cancel.recycle();
                    if(swipe){directions.check(dx<0?1012:1011);setSelection(0);}
                    else refresh();
                    return true;
                }
            }
            return super.dispatchTouchEvent(e);
        }
    }
    private final class FlightAdapter extends BaseAdapter{
        final ArrayList<Object> rows=new ArrayList<>();
        final Map<String,Integer> sizes=new HashMap<>();
        void update(ArrayList<Flight> flights){
            String anchor=null;int top=0;
            if(list.getFirstVisiblePosition()>0||touchedKey!=null)for(int i=0;i<list.getChildCount();i++){
                View v=list.getChildAt(i);
                if(v.getTag() instanceof String&&(touchedKey==null||touchedKey.equals(v.getTag()))){anchor=(String)v.getTag();top=v.getTop();break;}
            }
            touchedKey=null;rows.clear();sizes.clear();String last="";
            long now=System.currentTimeMillis();
            long startDate=range(now).date;boolean split=false;
            boolean dated=!handover&&!flights.isEmpty();
            firstDay.setVisibility(dated?View.VISIBLE:View.GONE);
            listTitle.setGravity(dated?Gravity.END:Gravity.START);
            if(handover)rows.add(marker(startDate));
            for(Flight f:flights){
                if(handover&&!split&&secondOnly.contains(f.key)){
                    split=true;last="";rows.add(marker(startDate+FlightLogic.DAY));
                }
                String day=FlightLogic.fmt(order(f),"dd/MM");
                if(!last.equals(day)){
                    long offset=FlightLogic.midnight(order(f))-FlightLogic.midnight(now);
                    String title=offset==0?tr("Today"):offset==FlightLogic.DAY?tr("Tomorrow"):offset==-FlightLogic.DAY?tr("Yesterday"):"";
                    String caption=(title.isEmpty()?"":title+" · ")+day;
                    if(dated&&last.isEmpty())firstDay.setText(caption);
                    else rows.add("#"+caption);
                    last=day;
                }
                if(grouped){
                    String key=(split?"1":"0")+FlightLogic.fmt(order(f),"dd/MM HH:00");
                    if(!sizes.containsKey(key)){rows.add(key);sizes.put(key,0);}
                    sizes.put(key,sizes.get(key)+1);
                    if(folded.contains(key))continue;
                }
                rows.add(f);
            }
            if(handover&&!split)rows.add(marker(startDate+FlightLogic.DAY));
            notifyDataSetChanged();
            if(anchor!=null)for(int i=0;i<rows.size();i++){
                Object obj=rows.get(i);
                if(obj instanceof Flight&&anchor.equals(((Flight)obj).key)){list.setSelectionFromTop(i+1,top);break;}
            }
        }
        public int getCount(){return rows.size();}
        public Object getItem(int i){return rows.get(i);}
        public long getItemId(int i){return i;}
        public int getViewTypeCount(){return 2;}
        public int getItemViewType(int i){return rows.get(i) instanceof String?1:0;}
        private void detailChip(Flow parent,String label,String value,String glyph){
            if(value.trim().isEmpty())return;
            TextView t=badge(value,glyph,muted,11);
            t.setContentDescription(tr(label)+" "+value);
            parent.addView(t);
        }
        private String rowClock(long value,long group){
            return FlightLogic.midnight(value)==FlightLogic.midnight(group)?clock(value):time(value);
        }
        public View getView(int i,View recycled,android.view.ViewGroup parent){
            if(getItem(i) instanceof String){
                String key=(String)getItem(i);
                if(key.startsWith("##")){
                    TextView marker=text(key.substring(2),12,Color.WHITE,true);marker.setBackgroundColor(0xff183c5b);pad(marker,7);return marker;
                }
                TextView title=text(key.startsWith("#")?key.substring(1):(folded.contains(key)?"▸ ":"▾ ")+key.substring(7)+" · "+sizes.get(key),sizeFor(12,13,15),arrivalColor,true);
                title.setBackgroundColor(headerBg);title.setPadding(dp(7),dp(sizeFor(4,6,8)),dp(7),dp(sizeFor(4,6,8)));return title;
            }
            int gap=sizeFor(2,4,7);
            LinearLayout item=recycled instanceof LinearLayout?(LinearLayout)recycled:row();
            item.removeAllViews();
            item.setPadding(dp(7),dp(gap),dp(7),dp(gap));
            item.setMinimumHeight(dp(sizeFor(42,52,66)));
            item.setBackgroundColor(i%2==0?bg:mix(bg,headerBg,0.43f));
            Flight f=(Flight)getItem(i);
            item.setTag(f.key);
            long now=System.currentTimeMillis(),groupTime=order(f),due=Board.eta(f);
            FlightLogic.Status s=f.status(now);
            int color=f.arrival?arrivalColor:departureColor;

            // Transparent tails need the same opaque surface in every theme.
            ImageView tail=new ImageView(MainActivity.this);
            tail.setScaleType(ImageView.ScaleType.FIT_CENTER);
            tail.setBackground(shape(TAIL_BG,TAIL_EDGE,5));
            tail.setImageDrawable(icon("plane",TAIL_ICON,20));
            tail.setContentDescription(tr(f.arrival?"Arrival":"Departure")+" · "+f.airline);
            pad(tail,2);
            int side=dp(sizeFor(32,38,46));
            LinearLayout.LayoutParams logoParams=new LinearLayout.LayoutParams(side,side);
            logoParams.rightMargin=dp(sizeFor(6,7,9));item.addView(tail,logoParams);
            logos.bind(tail,f.logo);

            LinearLayout left=col();
            LinearLayout name=row();
            TextView number=text((pins.contains(f.key)?"★ ":"")+f.number,sizeFor(14,15,17),fg,true);
            number.setMaxWidth(dp(Math.round(getResources().getConfiguration().screenWidthDp*.32f)));
            name.addView(number);
            TextView endpoint=text(Ui.route(f.arrival,f.route),sizeFor(12,13,15),color,true);
            leading(endpoint,f.arrival?"arrive":"depart",color,sizeFor(13,14,16));
            endpoint.setPadding(dp(6),0,0,0);endpoint.setCompoundDrawablePadding(dp(3));
            weighted(name,endpoint);add(left,name);

            Flow badges=new Flow(3);
            badges.addView(statusBadge(f,s,11));
            if(prefs.getBoolean("counter",false))detailChip(badges,"Check-in",f.checkin,"counter");
            if(prefs.getBoolean("gate",true))detailChip(badges,"Gate",f.gate,"gate");
            if(prefs.getBoolean("bags",false))detailChip(badges,"Carousel",f.carousel,"baggage");
            LinearLayout.LayoutParams chips=new LinearLayout.LayoutParams(-1,-2);
            chips.topMargin=dp(sizeFor(1,2,3));left.addView(badges,chips);
            if(common.contains(f.key))add(left,text("Both duties",11,arrivalColor,true));
            if(prefs.getBoolean("showChanges",true)&&changed.containsKey(f.key))add(left,changeNotice(changed.get(f.key)));
            weighted(item,left);

            // Keep sorting by activity. A recorded completion takes precedence
            // over an old estimate or check-in opening in the clock column.
            boolean completed=s.state==FlightLogic.State.COMPLETED;
            boolean actual=completed&&f.actual!=null;
            boolean opening=!completed&&prefs.getBoolean("activity",true)&&!f.arrival;
            long when=actual?f.actual:completed?f.scheduled:groupTime;
            String label=actual?"Actual":opening?"Opening":when==f.scheduled?"Scheduled":"Estimated";
            String stamp=rowClock(when,groupTime);
            LinearLayout right=col();right.setGravity(Gravity.END);right.setPadding(dp(4),0,0,0);
            int max=dp(Math.round(getResources().getConfiguration().screenWidthDp*.34f));
            TextView primaryTime=text((actual?tr("Actual")+" ":label.equals("Estimated")?tr("Est.")+" ":"")+stamp,
                sizeFor(13,14,16),fg,true);
            if(opening)leading(primaryTime,"counter",arrivalColor,12);
            primaryTime.setGravity(Gravity.END);primaryTime.setMaxWidth(max);
            primaryTime.setContentDescription(tr(label)+" "+stamp);
            right.addView(primaryTime);
            if(when!=f.scheduled){
                String value=rowClock(f.scheduled,groupTime);
                TextView planned=text(value,sizeFor(11,12,13),color,true);
                leading(planned,f.arrival?"arrive":"depart",color,12);
                planned.setGravity(Gravity.END);planned.setMaxWidth(max);
                planned.setContentDescription(tr("Scheduled")+" "+value);
                right.addView(planned);
            }
            if(!actual&&f.estimated!=null&&f.estimated!=when&&f.estimated!=f.scheduled){
                String value=rowClock(f.estimated,groupTime);
                TextView estimate=text(tr("Est.")+" "+value,sizeFor(11,12,13),s.delayed?(dark?0xffffcf71:0xff945000):muted,true);
                estimate.setContentDescription(tr("Estimated")+" "+value);
                estimate.setGravity(Gravity.END);estimate.setMaxWidth(max);right.addView(estimate);
            }
            if(prefs.getBoolean("eta",true)&&f.actual==null&&s.state.isOpen()){
                TextView countdown=text(Ui.countdown(due,now),sizeFor(11,12,13),due+60000L<=now?(dark?0xffffcf71:0xff945000):muted,false);
                countdown.setGravity(Gravity.END);countdown.setMaxWidth(max);right.addView(countdown);
            }
            item.addView(right,new LinearLayout.LayoutParams(-2,-2));
            return item;
        }
    }
    @Override public void onRequestPermissionsResult(int id,String[] permissions,int[] result){
        super.onRequestPermissionsResult(id,permissions,result);
        if(id!=85)return;
        if(result.length==0)prefs.edit().remove("notificationAsked").apply();
        updatePermissions();
        if(result.length==0||result[0]!=0)message("Alerts in app only");
    }
    @Override protected void onResume(){
        super.onResume();active=true;updates.resume();updatePermissions();
        if(Build.VERSION.SDK_INT>=24&&!observingNetwork){
            try{connectivity.registerDefaultNetworkCallback(networkState);observingNetwork=true;}
            catch(RuntimeException ignored){} // A periodic check is also available on API 23.
        }
        handler.removeCallbacks(tick);handler.post(tick);
    }
    @Override protected void onPause(){
        active=false;handler.removeCallbacks(tick);
        if(observingNetwork){connectivity.unregisterNetworkCallback(networkState);observingNetwork=false;}
        super.onPause();
    }
    @Override protected void onDestroy(){generation++;active=false;handler.removeCallbacksAndMessages(null);coordinator.shutdownNow();network.shutdownNow();updates.close();logos.close();if(printing!=null)printing.destroy();super.onDestroy();}
}
