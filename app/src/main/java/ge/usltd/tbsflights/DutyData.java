package ge.usltd.tbsflights;

import android.content.SharedPreferences;
import android.text.TextUtils;
import org.json.*;
import java.util.*;
import static ge.usltd.tbsflights.Ui.tr;
import static ge.usltd.tbsflights.FlightLogic.*;

final class DutyData {
    private static final String[] CONFIG={"startMin","lastMin","lead","arrival","refreshMin","muteFrom","muteTo","retention","load"};
    private static final int[] LOW={0,0,15,1,1,0,0,0,1}, HIGH={1439,1439,360,240,60,1439,1439,3650,100};
    private static final int[] DEFAULTS={590,590,120,30,2,0,0,0,80};
    private static final String[] WEB={"auto","showGate","showCheck","showBags","showEta","black","groups","activitySort","summary","showChanges"};
    private static final String[] LOCAL={"auto","gate","counter","bags","eta","black","grouped","activity","summary","showChanges"};
    private static final boolean[] FLAGS={true,true,false,false,true,false,false,true,false,true};
    private static final List<String> SIZES=Arrays.asList("compact","normal","comfortable");
    private static final Map<String,String> REGIONS=new HashMap<>();
    static {
        for(String group:"GE TBS BUS KUT|TR IST SAW AYT ESB ADB BJV DLM GZP TZX ADA COV|AE SHJ DXB DWC AUH RKT FJR|AZ GYD GNJ|AM EVN LWN|RU VKO SVO DME ZIA LED AER KRR MRV KZN UFA SVX OVB KUF ROV GOJ PEE CEK MCX IKT VOG ASF GRV KGD TJM OMS|KZ ALA NQZ TSE SCO GUW CIT AKX KGF|UZ TAS SKD BHK FEG UGC NMA|TM ASB|TJ DYU|KG FRU BSZ OSS|SA RUH DMM JED MED ELQ AHB|KW KWI|BH BAH|QA DOH|OM MCT SLL|IL TLV HFA ETM|JO AMM AQJ|LB BEY|IR IKA THR MHD IFN TBZ SYZ|IQ BGW EBL BSR NJF ISU|IN DEL BOM GOI GOX BLR HYD|PK ISB LHE KHI|CN URC PEK PKX PVG CAN SZX XIY CTU TFU HGH|HK HKG|KR ICN|JP NRT HND|TH BKK HKT|EG CAI SSH HRG HBE SPX|ET ADD|MA CMN|TN MIR NBE TUN|CY LCA PFO|GR ATH SKG HER RHO|IT FCO CIA MXP BGY VCE BLQ NAP BRI|DE MUC FRA BER DUS CGN STR HAM FMM DTM HHN NUE LEJ|PL WAW WMI KRK WRO KTW GDN|GB LHR LGW STN LTN MAN EDI|FR CDG ORY BVA NCE LYS MRS|NL AMS EIN|BE BRU CRL|AT VIE SZG|CH ZRH GVA BSL|CZ PRG|SK BTS|HU BUD|RS BEG|ME TIV TGD|HR ZAG SPU|ES MAD BCN VLC AGP|PT LIS OPO|LV RIX|LT VNO KUN|EE TLL|BY MSQ|UA KBP IEV ODS LWO|MD RMO KIV|RO OTP|BG SOF VAR BOJ|DK CPH|SE ARN|FI HEL|NO OSL|AL TIA|MK SKP OHD|SI LJU|MT MLA|IE DUB|US JFK EWR IAD ORD|MV MLE|LK CMB|BD DAC".split("[|]")){
            String[] codes=group.split(" ");
            for(int i=1;i<codes.length;i++)REGIONS.put(codes[i],codes[0]);
        }
    }
    static String flag(String code){
        String cc=REGIONS.get(code);
        return cc==null?"":new String(new int[]{127397+cc.charAt(0),127397+cc.charAt(1)},0,2)+" ";
    }
    static boolean quiet(SharedPreferences p,long now){
        int a=p.getInt("muteFrom",0),b=p.getInt("muteTo",0),m=(int)((now-midnight(now))/MINUTE);
        return a!=b&&(a<b?m>=a&&m<b:m>=a||m<b);
    }
    static JSONObject note(SharedPreferences p,Flight f){
        try{return new JSONObject(p.getString("note."+f.key,"{}"));}catch(JSONException e){return new JSONObject();}
    }
    static String type(JSONObject v,Flight f){return v.optString("type").isEmpty()?f.type:v.optString("type");}
    static String reg(JSONObject v,Flight f){return v.optString("reg").isEmpty()?f.reg:v.optString("reg");}
    static int seats(JSONObject v,Flight f){return v.optInt("seats")>0?v.optInt("seats"):f.seats;}
    private static String iso(long t){return t==0?"":fmt(t,"yyyy-MM-dd");}
    static String config(SharedPreferences p)throws JSONException{
        JSONObject s=new JSONObject(),r=new JSONObject(),rules=new JSONObject();
        for(int i=0;i<CONFIG.length;i++)s.put(CONFIG[i],p.getInt(CONFIG[i],DEFAULTS[i]));
        for(int i=0;i<WEB.length;i++)s.put(WEB[i],p.getBoolean(LOCAL[i],FLAGS[i]));
        s.put("density",SIZES.get(p.getInt("density",1)));
        Roster roster=Board.roster(p);
        r.put("sector",roster.sector).put("mine",p.getInt("mine",4)).put("away",roster.away)
          .put("anchor",iso(roster.anchor)).put("first",iso(roster.first)).put("last",iso(roster.last));
        for(String k:p.getStringSet("rules",Collections.emptySet()))rules.put(k,p.getInt(k,120));
        return new JSONObject().put("format","tbs.settings.v1").put("settings",s).put("roster",r).put("rules",rules).toString(2);
    }
    private static int checked(JSONObject obj,String key,int min,int max)throws JSONException{
        Object v=obj.get(key);
        if(!(v instanceof Integer)||(int)v<min||(int)v>max)throw new JSONException(key);
        return (int)v;
    }
    private static long parseDay(String text)throws JSONException{
        if(text.isEmpty())return 0;
        if(!text.matches("20[0-9]{2}-[0-9]{2}-[0-9]{2}"))throw new JSONException("date");
        Long t=stamp(text.substring(8)+"."+text.substring(5,7)+"."+text.substring(0,4)+" 00:00");
        if(t==null)throw new JSONException("date");return t;
    }
    // Build a pending editor so no partial import reaches SharedPreferences.
    static SharedPreferences.Editor validate(SharedPreferences p,String data)throws JSONException{
        JSONObject obj=new JSONObject(data),s=obj.getJSONObject("settings"),r=obj.getJSONObject("roster"),rules=obj.getJSONObject("rules");
        int density=SIZES.indexOf(s.getString("density"));
        if(!"tbs.settings.v1".equals(obj.getString("format"))||density<0)throw new JSONException("settings");
        SharedPreferences.Editor ed=p.edit().putInt("density",density);
        for(int i=0;i<CONFIG.length;i++)ed.putInt(CONFIG[i],checked(s,CONFIG[i],LOW[i],HIGH[i]));
        for(int i=0;i<WEB.length;i++){
            // Older v1 backups predate the row change switch.
            if(WEB[i].equals("showChanges")&&!s.has(WEB[i])){
                ed.putBoolean(LOCAL[i],FLAGS[i]);
                continue;
            }
            if(!(s.get(WEB[i]) instanceof Boolean))throw new JSONException(WEB[i]);
            ed.putBoolean(LOCAL[i],s.getBoolean(WEB[i]));
        }
        int away=checked(r,"away",0,4);
        long anchor=parseDay(r.getString("anchor")),first=parseDay(r.getString("first")),last=parseDay(r.getString("last"));
        if(anchor==0||away>0&&(first<=anchor||last<first))throw new JSONException("roster");
        ed.putLong("anchor",anchor).putLong("first",first).putLong("last",last)
            .putInt("sector",checked(r,"sector",1,4)).putInt("mine",checked(r,"mine",1,4)).putInt("away",away);
        for(String k:p.getStringSet("rules",Collections.emptySet()))ed.remove(k);
        Set<String> keys=new HashSet<>();
        for(Iterator<String> it=rules.keys();it.hasNext();){
            String k=it.next();if(!k.matches("(D:[A-Z]{3}|A:[A-Z0-9]{2})"))throw new JSONException(k);
            keys.add(k);ed.putInt(k,checked(rules,k,15,360));
        }
        return ed.putStringSet("rules",keys);
    }
    static String full(Long t){return t==null?"":fmt(t,"dd.MM.yyyy HH:mm");}
    static final class Report {
        final List<String[]> grid=new ArrayList<>();
        final List<String> lines=new ArrayList<>();
        final Counts counts=new Counts();
        final String name;
        int peak=0;
        long at=0;
        Report(SharedPreferences p,List<Flight> rows,Window w,Window two,long seen){
            name="TBS-"+iso(w.date)+(two==null?"":"-2");
            Window incoming=Board.duty(p,w.date+DAY);
            long now=System.currentTimeMillis();
            int load=p.getInt("load",80),arrival=p.getInt("arrival",30);
            List<String> shared=new ArrayList<>();
            Map<Long,Integer> events=new TreeMap<>();
            int known=0,totalSeats=0;
            String[] columns={"Flight","Direction","Route","Scheduled","Estimated","Actual","Activity time","Status","Gate","Check-in","Carousel","Aircraft type","Registration","Seats"};
            for(int i=0;i<columns.length;i++)columns[i]=tr(columns[i]);grid.add(columns);
            for(Flight f:rows){
                boolean a=Board.includes(p,w,f),b=Board.includes(p,incoming,f);
                if(!a&&(two==null||!b))continue;
                Status status=f.status(now);counts.add(status.state);
                if(a&&b&&status.state.isOpen())shared.add(f.number+" · "+f.route+" · "+fmt(f.scheduled,"HH:mm")+" · "+tr(status.displayLabel()));
                JSONObject entry=note(p,f);int n=seats(entry,f);
                long activity=Board.activity(p,f);
                grid.add(new String[]{f.number,tr(f.arrival?"Arrival":"Departure"),f.arrival?f.route+" → TBS":"TBS → "+f.route,
                    full(f.scheduled),full(f.estimated),full(f.actual),full(activity),tr(status.displayLabel()),f.gate,f.checkin,f.carousel,type(entry,f),reg(entry,f),n>0?""+n:""});
                if(status.state==State.CANCELLED||status.state==State.DIVERTED)continue;
                if(n>0){known++;totalSeats+=n;}
                long eta=f.actual==null?Board.eta(f):f.actual;
                long start=Math.max(f.arrival?eta:activity,Math.min(w.handling,w.start));
                long end=Math.min(two==null?w.end:two.end,f.arrival?eta+arrival*MINUTE:Math.max(eta,f.scheduled));
                if(start<end){edge(events,start,1);edge(events,end,-1);}
            }
            int active=0;
            for(Map.Entry<Long,Integer> point:events.entrySet()){
                active+=point.getValue();if(active>peak){peak=active;at=point.getKey();}
            }
            Roster roster=Board.roster(p);
            lines.add(tr("Sector")+" "+roster.at(w.date)+(two==null?"":" → "+tr("Sector")+" "+roster.at(two.date)));
            lines.add(full(w.start)+" → "+full(two==null?w.end:two.end));
            lines.add(tr("Remaining")+" "+counts.remaining+" · "+tr("Counted")+" "+counts.total());
            lines.add(tr("Check-in open")+" +"+counts.counterOpen+" · "+tr("Boarding")+" +"+counts.boarding+" · "+tr("Last call")+" +"+counts.lastCall);
            lines.add(tr("Completed")+" "+counts.completed+" · "+tr("Cancelled")+" "+counts.cancelled+" · "+tr("Diverted")+" "+counts.diverted);
            lines.add(tr("Projected peak")+" "+peak+(at==0?"":" · "+full(at)));
            lines.add(tr("Flights with seat data")+" "+known+"/"+(grid.size()-1-counts.cancelled-counts.diverted));
            lines.add(tr("Estimated passengers")+" · "+(known==0?"—":Math.round(totalSeats*load/100.0)+" ("+load+"%)"));
            lines.add(tr("Shared active flights")+" · "+shared.size());lines.addAll(shared);
            lines.add(tr("Last observation")+" · "+full(seen));
        }
        private void edge(Map<Long,Integer> map,long t,int n){map.put(t,map.containsKey(t)?map.get(t)+n:n);}
        String export(int mode){
            StringBuilder out=new StringBuilder();
            if(mode==0)out.append('\uFEFF');
            if(mode==1)out.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?><?mso-application progid=\"Excel.Sheet\"?><Workbook xmlns=\"urn:schemas-microsoft-com:office:spreadsheet\" xmlns:ss=\"urn:schemas-microsoft-com:office:spreadsheet\"><Worksheet ss:Name=\"TBS\"><Table>");
            if(mode==2)out.append("<!doctype html><meta charset=utf-8><style>@page{size:landscape}body{font:10pt sans-serif}table{border-collapse:collapse;font-size:7pt}td{padding:2px;border:1px solid #888}tr:first-child{font-weight:bold}</style><h2>TBS · ").append(tr("Handover report")).append("</h2><p>").append(TextUtils.htmlEncode(TextUtils.join("\n",lines)).replace("\n","<br>")).append("</p><table>");
            for(String[] row:grid){
                out.append(mode==0?"":mode==1?"<Row>":"<tr>");
                for(int i=0;i<row.length;i++){
                    String value=row[i].replaceAll("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F]","");
                    if(mode==0){
                        if(i>0)out.append(',');
                        if(value.matches("(?s)\\s*[-+@=].*"))value="'"+value;
                        out.append('"').append(value.replace("\"","\"\"")).append('"');
                    }else out.append(mode==1?"<Cell><Data ss:Type=\"String\">":"<td>").append(TextUtils.htmlEncode(value)).append(mode==1?"</Data></Cell>":"</td>");
                }
                out.append(mode==0?"\r\n":mode==1?"</Row>":"</tr>");
            }
            if(mode==1)out.append("</Table></Worksheet></Workbook>");
            if(mode==2)out.append("</table>");
            return out.toString();
        }
    }
    static synchronized void archive(SharedPreferences p,MainActivity.Snapshot snap,Window w){
        if(!snap.key.equals(w.key()))return;
        Report r=new Report(p,snap.flights,w,null,snap.fetched);
        if(r.grid.size()==1)return;
        JSONArray records=Board.array(p.getString("reports","[]")),out=new JSONArray();
        out.put(new JSONArray().put((Object)w.date).put((Object)snap.fetched).put(r.peak).put((Object)r.at).put(r.counts.total()));
        for(int i=0;i<records.length()&&out.length()<120;i++){
            JSONArray item=records.optJSONArray(i);
            if(item.optLong(0)!=w.date)out.put(item);else if(item.optLong(1)>snap.fetched)return;
        }
        p.edit().putString("reports",out.toString()).apply();
    }
}
