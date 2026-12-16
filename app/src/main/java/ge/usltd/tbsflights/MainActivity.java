package ge.usltd.tbsflights;

import android.app.*;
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
    private AirlineLogos logos;
    private SharedPreferences prefs,cache;
    private boolean next,showAll,summary,auto=true,active,busy,dark;
    private int direction=0; private volatile int generation=0; private String airline="",route="",flight="";
    private int bg,fg,muted,accent,headerBg,dividerColor,arrivalColor,departureColor;
    private TextView window,sync,listTitle; private CountRow stats,arrStats,depStats; private TextView[] totals; private ImageButton refresh,filter; private ProgressBar progress;private ListView list;private FlightAdapter adapter;private Snapshot snapshot; private String error="";
    private final Runnable tick=new Runnable(){public void run(){if(!active)return;FlightLogic.Window w=FlightLogic.window(System.currentTimeMillis(),next);if(!busy&&((snapshot!=null&&!w.key().equals(snapshot.key))||(auto&&(snapshot==null||System.currentTimeMillis()-snapshot.fetched>=120000))))refresh();else render();handler.postDelayed(this,30000);}};
    @Override public void onCreate(Bundle state){
        dark=(getResources().getConfiguration().uiMode&Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES;setTheme(dark?android.R.style.Theme_Material_NoActionBar:android.R.style.Theme_Material_Light_NoActionBar);super.onCreate(state);
        bg=dark?0xff101820:Color.WHITE;fg=dark?0xffe6edf5:0xff182633;muted=dark?0xffa4b4c5:0xff536575;accent=dark?0xff172c40:0xff183c5b;
        headerBg=dark?0xff18232e:0xfff0f5fa;dividerColor=dark?0xff2a3948:0xffdbe5ed;arrivalColor=dark?0xff8ec5ee:0xff226a99;departureColor=dark?0xff91d0ad:0xff287648;
        getWindow().setStatusBarColor(accent);getWindow().setNavigationBarColor(bg);getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        prefs=getSharedPreferences("settings",MODE_PRIVATE);cache=getSharedPreferences("native_range_v4",MODE_PRIVATE);
        next=prefs.getBoolean("next",false);direction=prefs.getInt("direction",0);showAll=prefs.getBoolean("all",false);summary=prefs.getBoolean("summary",false);auto=prefs.getBoolean("auto",true);airline=prefs.getString("airline","");route=prefs.getString("route","");flight=prefs.getString("flight","");
        logos=new AirlineLogos(getCacheDir());
        buildUi();render();refresh();
    }
    private int dp(float v){return Math.round(v*getResources().getDisplayMetrics().density);}
    private TextView text(String s,int size,int color,boolean bold){TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);t.setIncludeFontPadding(false);if(bold)t.setTypeface(null,Typeface.BOLD);return t;}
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
        b.setContentDescription(description);if(Build.VERSION.SDK_INT>=26)b.setTooltipText(description);
        else b.setOnLongClickListener(v->{Toast.makeText(this,b.getContentDescription(),Toast.LENGTH_SHORT).show();return true;});
        return b;
    }
    private static int mix(int a,int b,float f){return Color.rgb(Math.round(Color.red(a)*(1-f)+Color.red(b)*f),Math.round(Color.green(a)*(1-f)+Color.green(b)*f),Math.round(Color.blue(a)*(1-f)+Color.blue(b)*f));}
    private int readable(int c){return mix(c,dark?Color.WHITE:Color.BLACK,dark?0.34f:0.38f);}
    private GradientDrawable shape(int fill,int stroke,int radius){GradientDrawable d=new GradientDrawable();d.setColor(fill);d.setCornerRadius(dp(radius));if(stroke!=0)d.setStroke(dp(1),stroke);return d;}
    private void styleBadge(TextView t,String glyph,int color){
        t.setTextColor(readable(color));t.setBackground(shape(mix(headerBg,color,dark?0.16f:0.10f),mix(headerBg,color,0.38f),4));
        t.setPadding(dp(5),dp(3),dp(5),dp(3));t.setMinHeight(dp(20));t.setGravity(Gravity.CENTER);t.setMaxLines(1);t.setEllipsize(TextUtils.TruncateAt.END);
        t.setCompoundDrawablesRelative(glyph==null?null:icon(glyph,color,13),null,null,null);t.setCompoundDrawablePadding(dp(3));
    }
    private TextView badge(String value,String glyph,int color,int size){TextView t=text(value,size,color,true);styleBadge(t,glyph,color);return t;}
    private void cell(LinearLayout parent,View view,float weight){LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,weight);if(parent.getChildCount()>0)lp.leftMargin=dp(3);parent.addView(view,lp);}
    private RadioGroup segments(String[] labels,String[] icons,int base,int selected){
        RadioGroup g=new RadioGroup(this);g.setOrientation(RadioGroup.HORIZONTAL);g.setPadding(0,dp(3),0,dp(3));
        for(int i=0;i<labels.length;i++){
            RadioButton b=new RadioButton(this);b.setId(base+i);b.setText(labels[i]);b.setTextSize(12);b.setTypeface(null,Typeface.BOLD);b.setIncludeFontPadding(false);b.setGravity(Gravity.CENTER);b.setButtonDrawable((Drawable)null);b.setMinHeight(0);b.setMinimumHeight(0);b.setMinWidth(0);b.setMinimumWidth(0);b.setPadding(dp(5),0,dp(5),0);b.setSingleLine(true);
            StateListDrawable states=new StateListDrawable();states.addState(new int[]{android.R.attr.state_checked},shape(accent,0,5));states.addState(new int[]{},shape(bg,dividerColor,5));
            b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x337f9fbd),states,shape(Color.WHITE,0,5)));
            ColorStateList colors=new ColorStateList(new int[][]{new int[]{android.R.attr.state_checked},new int[]{}},new int[]{Color.WHITE,fg});b.setTextColor(colors);
            if(icons!=null&&icons[i]!=null){Drawable d=icon(icons[i],fg,15);d.setTintList(colors);b.setCompoundDrawablesRelative(d,null,null,null);b.setCompoundDrawablePadding(dp(3));}
            RadioGroup.LayoutParams lp=new RadioGroup.LayoutParams(0,dp(36),1);if(i>0)lp.leftMargin=dp(4);g.addView(b,lp);
        }g.check(base+selected);return g;
    }
    private final class CountRow extends LinearLayout{
        final TextView label,counterOpen,boarding,lastCall;final String name;
        CountRow(String name,String glyph,int color,boolean large){super(MainActivity.this);this.name=name;setOrientation(HORIZONTAL);setGravity(Gravity.CENTER_VERTICAL);setPadding(0,dp(2),0,dp(2));
            label=text(name+" —",large?14:13,color,true);label.setMaxLines(1);label.setEllipsize(TextUtils.TruncateAt.END);if(glyph!=null)leading(label,glyph,color,16);addView(label,new LinearLayout.LayoutParams(0,-2,2.1f));
            counterOpen=badge("—","counter",0xff6f58e7,12);boarding=badge("—","boarding",0xffff0000,12);lastCall=badge("—","last_call",0xffff0000,12);
            cell(this,counterOpen,1);cell(this,boarding,1);cell(this,lastCall,1);show(null);
        }
        void show(FlightLogic.Counts c){label.setText(name+" "+(c==null?"—":c.remaining));
            TextView[] views={counterOpen,boarding,lastCall};String[] names={"Counter open","Boarding","Last call"};int[] values=c==null?new int[]{0,0,0}:new int[]{c.counterOpen,c.boarding,c.lastCall};
            label.setContentDescription(name+" remaining "+(c==null?"unavailable":c.remaining));for(int i=0;i<views.length;i++){views[i].setText(c==null?"—":"+"+values[i]);views[i].setContentDescription(name+" "+names[i]+" "+(c==null?"unavailable":values[i]));}
        }
    }
    private String statusIcon(FlightLogic.Status s){
        switch(s.state){case COUNTER_OPEN:return "counter";case BOARDING:return "boarding";case LAST_CALL:return "last_call";case GATE_CLOSED:return "gate_closed";case COMPLETED:return "check";case CANCELLED:return "cancel";case DIVERTED:return "divert";default:break;}
        if("Delayed".equals(s.phase))return "clock";
        if(s.remark.trim().isEmpty())return s.overdue?"warning":"clock";switch(s.remark.trim().toUpperCase(Locale.ROOT)){case "ON TIME":case "DELAYED":return "clock";case "COUNTER OPEN":return "counter";case "GO TO GATE":return "go_gate";default:return "info";}
    }
    private CheckBox check(String s,boolean checked){CheckBox c=new CheckBox(this);c.setText(s);c.setTextColor(fg);c.setChecked(checked);return c;}
    private void buildUi(){
        LinearLayout root=col();root.setBackgroundColor(bg);
        LinearLayout top=row();top.setPadding(dp(12),0,dp(2),0);top.setBackgroundColor(accent);top.setMinimumHeight(dp(48));
        TextView title=text("TBS Flights",18,Color.WHITE,true);leading(title,"plane",Color.WHITE,23);weighted(top,title);
        refresh=action("refresh","Refresh flights");top.addView(refresh,new LinearLayout.LayoutParams(dp(48),dp(48)));refresh.setOnClickListener(v->refresh());
        filter=action("settings","Options");top.addView(filter,new LinearLayout.LayoutParams(dp(48),dp(48)));filter.setOnClickListener(v->filters());add(root,top);
        progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);progress.setIndeterminate(true);root.addView(progress,new LinearLayout.LayoutParams(-1,dp(2)));progress.setVisibility(View.INVISIBLE);
        LinearLayout header=col();header.setBackgroundColor(headerBg);header.setPadding(dp(8),dp(2),dp(8),dp(3));
        RadioGroup periods=segments(new String[]{"Current shift","Next shift"},new String[]{"calendar","calendar"},1001,next?1:0);periods.setOnCheckedChangeListener((g,id)->{next=id==1002;saveSettings();refresh();});add(header,periods);
        LinearLayout dates=row();window=text("",12,muted,true);leading(window,"calendar",muted,13);weighted(dates,window);sync=badge("—","refresh",muted,10);dates.addView(sync);sync.setOnClickListener(v->{if(!error.isEmpty())new AlertDialog.Builder(this).setTitle("Sync error").setMessage(error).setPositiveButton("OK",null).show();});add(header,dates);
        stats=new CountRow("Remaining",null,fg,true);arrStats=new CountRow("ARR","arrive",arrivalColor,false);depStats=new CountRow("DEP","depart",departureColor,false);add(header,stats);add(header,arrStats);add(header,depStats);
        LinearLayout metrics=row();metrics.setPadding(0,dp(3),0,dp(2));totals=new TextView[]{badge("— total","list",muted,11),badge("— done","check",departureColor,11),badge("— cancel","cancel",0xffd84a4a,11),badge("— divert","divert",0xffb07830,11)};for(TextView t:totals)cell(metrics,t,1);add(header,metrics);
        RadioGroup dirs=segments(new String[]{"Both","ARR","DEP"},new String[]{"plane","arrive","depart"},1010,direction);dirs.setOnCheckedChangeListener((g,id)->{direction=id-1010;saveSettings();render();});add(header,dirs);
        listTitle=text("",11,muted,true);leading(listTitle,"list",muted,13);listTitle.setPadding(0,dp(1),0,dp(2));add(header,listTitle);
        list=new ListView(this);list.setCacheColorHint(Color.TRANSPARENT);list.setDivider(new android.graphics.drawable.ColorDrawable(dividerColor));list.setDividerHeight(dp(1));list.addHeaderView(header,null,false);adapter=new FlightAdapter();list.setAdapter(adapter);root.addView(list,new LinearLayout.LayoutParams(-1,0,1));setContentView(root);
        list.setOnItemClickListener((parent,view,pos,id)->{Object obj=parent.getItemAtPosition(pos);if(obj instanceof Flight)details((Flight)obj);});
    }
    private static void colored(SpannableStringBuilder s,String value,int color){int start=s.length();s.append(value);s.setSpan(new ForegroundColorSpan(color),start,s.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);}
    private void saveSettings(){prefs.edit().putBoolean("next",next).putInt("direction",direction).putBoolean("all",showAll).putBoolean("summary",summary).putBoolean("auto",auto).putString("airline",airline).putString("route",route).putString("flight",flight).apply();}
    private void filters(){
        LinearLayout form=col();pad(form,12);CheckBox aAll=check("Show completed / cancelled / diverted",showAll),aSummary=check("Summary only",summary),aAuto=check("Auto refresh",auto);add(form,aAll);add(form,aSummary);add(form,aAuto);
        EditText a=new EditText(this),r=new EditText(this),f=new EditText(this);a.setHint("Airline name or code");r.setHint("Route or city");f.setHint("Flight number");a.setText(airline);r.setText(route);f.setText(flight);add(form,a);add(form,r);add(form,f);ScrollView scroll=new ScrollView(this);scroll.addView(form);
        new AlertDialog.Builder(this).setTitle("Options").setIcon(icon("settings",muted,24)).setView(scroll).setPositiveButton("Apply",(d,w)->{showAll=aAll.isChecked();summary=aSummary.isChecked();auto=aAuto.isChecked();airline=a.getText().toString().trim();route=r.getText().toString().trim();flight=f.getText().toString().trim();saveSettings();render();}).setNeutralButton("Clear filters",(d,w)->{airline=route=flight="";showAll=aAll.isChecked();summary=aSummary.isChecked();auto=aAuto.isChecked();saveSettings();render();}).setNegativeButton("Cancel",null).show();
    }
    private static String time(Long t){return t==null?"—":FlightLogic.fmt(t,"dd/MM HH:mm");}
    private void details(Flight f){
        FlightLogic.Status s=f.status(System.currentTimeMillis());
        StringBuilder body=new StringBuilder(f.airline);
        if(!f.city.isEmpty())body.append("\n").append(f.city);
        body.append("\n\nStatus: ").append(s.displayLabel());
        if(s.remark.trim().isEmpty())body.append(" (no TAV remark)");
        body.append("\nScheduled: ").append(time(f.scheduled));
        if(f.estimated!=null&&f.estimated!=f.scheduled)body.append("\nEstimated: ").append(time(f.estimated));
        if(f.actual!=null)body.append("\nActual (ATAD): ").append(time(f.actual));
        if(!f.gate.isEmpty())body.append("\nGate: ").append(f.gate);
        if(!f.checkin.isEmpty())body.append("\nCheck-in: ").append(f.checkin);
        if(!f.carousel.isEmpty())body.append("\nCarousel: ").append(f.carousel);
        LinearLayout panel=col();
        panel.setPadding(dp(18),dp(14),dp(18),0);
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
                .setPositiveButton("Close",null).show();
            full.setOnClickListener(t->expanded.dismiss());
        });
        flag.setEnabled(false);
        logos.bindDetail(flag,f.logo);
        head.addView(flag,new LinearLayout.LayoutParams(dp(88),dp(88)));
        TextView title=text(f.number+" · "+f.route,20,fg,true);
        title.setPadding(dp(12),0,0,0);
        weighted(head,title);
        add(panel,head);
        TextView message=text(body.toString(),16,fg,false);
        message.setPadding(0,dp(8),0,0);
        add(panel,message);
        ScrollView scroll=new ScrollView(this);
        scroll.addView(panel);
        AlertDialog dialog=new AlertDialog.Builder(this).setView(scroll).setPositiveButton("OK",null).show();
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
        final int id=++generation;final FlightLogic.Window w=FlightLogic.window(System.currentTimeMillis(),next);busy=true;error="";if(snapshot!=null&&!snapshot.key.equals(w.key()))snapshot=null;render();
        coordinator.execute(()->{if(id!=generation)return;Snapshot cached=readCache(w);if(cached!=null)handler.post(()->{if(id==generation&&snapshot==null){snapshot=cached;render();}});
            Future<JSONObject> ar=network.submit(()->TavApi.fetch("ARR",w)),de=network.submit(()->TavApi.fetch("DEP",w));try{JSONObject a=ar.get(),d=de.get();long t=System.currentTimeMillis();Snapshot s=new Snapshot(w,a,d,t);saveCache(w,a,d,t);handler.post(()->{if(id!=generation)return;snapshot=s;busy=false;error="";render();});}catch(Exception ex){ar.cancel(true);de.cancel(true);Throwable cause=ex.getCause()==null?ex:ex.getCause();String message=cause.getClass().getSimpleName()+": "+String.valueOf(cause.getMessage());handler.post(()->{if(id!=generation)return;busy=false;error=message;if(snapshot==null)snapshot=cached;render();});}
        });
    }
    private boolean match(String s,String q){return s.toLowerCase(Locale.ROOT).contains(q.toLowerCase(Locale.ROOT));}
    private void render(){if(window==null)return;long now=System.currentTimeMillis();FlightLogic.Window w=FlightLogic.window(now,next);window.setText(time(w.start)+" → "+time(w.end));progress.setVisibility(busy?View.VISIBLE:View.INVISIBLE);refresh.setEnabled(!busy);refresh.setAlpha(busy?0.45f:1f);boolean hasFilter=!airline.isEmpty()||!route.isEmpty()||!flight.isEmpty();filter.setImageDrawable(icon(hasFilter?"settings_active":"settings",hasFilter?0xffffdc85:Color.WHITE,24));filter.setContentDescription(hasFilter?"Options — filters active":"Options");if(Build.VERSION.SDK_INT>=26)filter.setTooltipText(filter.getContentDescription());
        arrStats.setVisibility(direction==2?View.GONE:View.VISIBLE);depStats.setVisibility(direction==1?View.GONE:View.VISIBLE);
        ArrayList<Flight> visible=new ArrayList<>();if(snapshot==null||!snapshot.key.equals(w.key())){stats.show(null);arrStats.show(null);depStats.show(null);String[] labels={"total","done","cancel","divert"};for(int i=0;i<totals.length;i++)totals[i].setText("— "+labels[i]);
            int c=busy?arrivalColor:0xffd84a4a;styleBadge(sync,busy?"refresh":"warning",c);sync.setText(busy?"Syncing":error.isEmpty()?"No data":"Error");listTitle.setText("Flights");adapter.update(visible);return;}
        FlightLogic.Counts counts=new FlightLogic.Counts(),arr=new FlightLogic.Counts(),dep=new FlightLogic.Counts();
        for(Flight f:snapshot.flights){if(!w.includesFlight(f.arrival,f.scheduled,f.estimated)||(direction==1&&!f.arrival)||(direction==2&&f.arrival)||(!match(f.airline,airline)&&!match(f.number,airline))||(!match(f.route,route)&&!match(f.city,route))||!match(f.number,flight))continue;
            FlightLogic.Status s=f.status(now);counts.add(s.state);(f.arrival?arr:dep).add(s.state);if(!summary&&(showAll||s.state.isOpen()))visible.add(f);
        }
        stats.show(counts);arrStats.show(arr);depStats.show(dep);arrStats.setVisibility(direction==2?View.GONE:View.VISIBLE);depStats.setVisibility(direction==1?View.GONE:View.VISIBLE);
        int[] values={counts.total(),counts.completed,counts.cancelled,counts.diverted};String[] labels={"total","done","cancel","divert"};for(int i=0;i<totals.length;i++)totals[i].setText(values[i]+" "+labels[i]);
        boolean stale=!error.isEmpty()||now-snapshot.fetched>300000;styleBadge(sync,busy?"refresh":stale?"warning":"check",busy?arrivalColor:stale?0xffd18a25:departureColor);sync.setText(busy?"Syncing":(stale?"Stale ":"")+FlightLogic.fmt(snapshot.fetched,"HH:mm"));sync.setContentDescription((busy?"Syncing, ":stale?"Stale, ":"Synced, ")+time(snapshot.fetched));
        listTitle.setText(summary?"Summary only":(showAll?"All flights":"Open flights")+" · "+visible.size());adapter.update(visible);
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
            directionBox.addView(directionText,new LinearLayout.LayoutParams(-2,-2));directionBox.setContentDescription((f.arrival?"Arrival ":"Departure ")+f.airline);LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(dp(42),-2);bp.rightMargin=dp(7);item.addView(directionBox,bp);
            LinearLayout left=col();TextView primary=text("",14,fg,true);SpannableStringBuilder line=new SpannableStringBuilder(f.number+"  ");colored(line,f.route,dirColor);primary.setText(line);primary.setMaxLines(1);primary.setEllipsize(TextUtils.TruncateAt.END);add(left,primary);
            TextView remark=badge(s.displayLabel(),statusIcon(s),s.color,11);remark.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);remark.setMaxLines(2);LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(-2,-2);rp.topMargin=dp(2);left.addView(remark,rp);weighted(item,left);
            LinearLayout right=col();right.setGravity(Gravity.END);right.setPadding(dp(5),0,0,0);TextView scheduled=text(time(f.scheduled),13,fg,true);scheduled.setGravity(Gravity.END);scheduled.setMaxLines(1);scheduled.setHorizontallyScrolling(false);
            int dateWidth=(int)Math.ceil(scheduled.getPaint().measureText(scheduled.getText().toString()))+dp(5);
            right.addView(scheduled,new LinearLayout.LayoutParams(dateWidth,-2));
            LinearLayout sub=row();sub.setGravity(Gravity.END);if(f.estimated!=null&&f.estimated!=f.scheduled){TextView est=badge(FlightLogic.fmt(f.estimated,"HH:mm"),"clock",s.delayed?0xffc98420:muted,10);sub.addView(est);}if(!f.gate.isEmpty()){TextView gate=badge(f.gate,"gate",muted,10);gate.setContentDescription("Gate "+f.gate);gate.setMaxWidth(dp(68));LinearLayout.LayoutParams gp=new LinearLayout.LayoutParams(-2,-2);if(sub.getChildCount()>0)gp.leftMargin=dp(3);sub.addView(gate,gp);}if(sub.getChildCount()>0){LinearLayout.LayoutParams sp=new LinearLayout.LayoutParams(-2,-2);sp.topMargin=dp(2);right.addView(sub,sp);}item.addView(right,new LinearLayout.LayoutParams(-2,-2));return item;
        }
    }
    @Override protected void onResume(){super.onResume();active=true;handler.removeCallbacks(tick);handler.postDelayed(tick,1000);}
    @Override protected void onPause(){active=false;handler.removeCallbacks(tick);super.onPause();}
    @Override protected void onDestroy(){generation++;active=false;handler.removeCallbacksAndMessages(null);coordinator.shutdownNow();network.shutdownNow();logos.close();super.onDestroy();}
}
