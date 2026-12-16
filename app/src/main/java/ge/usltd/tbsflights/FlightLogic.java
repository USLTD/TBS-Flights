package ge.usltd.tbsflights;

import java.text.*;
import java.util.*;

/** Pure Java domain logic; Android-independent and unit tested. */
public final class FlightLogic {
    private FlightLogic() {}

    // Only a safe basename can reach the fixed TAV image host and cache.
    static String logoName(String supplied,String iata){
        String name=supplied==null?"":supplied.trim();
        name=name.replaceFirst("(?i)^https?://mobileapp[.]tavitlab[.]com/airlines(?:-new)?/","");
        if(name.matches("(?i)[a-z0-9_-]{1,48}[.](gif|png)"))
            return name.substring(0,name.length()-4)+".png";
        String code=iata==null?"":iata.trim().toUpperCase(Locale.ROOT);
        return code.matches("[A-Z0-9]{2}")?code+".png":"";
    }
    public static final TimeZone TZ=TimeZone.getTimeZone("Asia/Tbilisi");
    public static final long MINUTE=60000L;
    public static final long CHECK_IN_LEAD=120*MINUTE;
    public static final int SHIFT_START_HOUR=9, SHIFT_START_MINUTE=50, SHIFT_END_HOUR=11;
    static SimpleDateFormat format(String pattern){ SimpleDateFormat f=new SimpleDateFormat(pattern,Locale.US); f.setTimeZone(TZ); f.setLenient(false); return f; }
    public static String fmt(long t,String pattern){return format(pattern).format(new Date(t));}
    public static Long stamp(String raw){
        if(raw==null||raw.trim().isEmpty())return null;
        String s=raw.trim(); String p=s.matches("\\d{2}\\.\\d{2}\\.\\d{4} \\d{2}:\\d{2}")?"dd.MM.yyyy HH:mm":s.matches("\\d{2}\\.\\d{2}\\.\\d{4} \\d{2}:\\d{2}:\\d{2}")?"dd.MM.yyyy HH:mm:ss":null;
        if(p==null)return null; ParsePosition pos=new ParsePosition(0); Date d=format(p).parse(s,pos); return d!=null&&pos.getIndex()==s.length()?d.getTime():null;
    }
    public static final class Window {
        public final long start,end; public final String from,to;
        public final long lead;
        Window(long s,long e,long lead){this.lead=lead;start=s;end=e;from=fmt(s,"yyyy-MM-dd");to=fmt(e+lead-1,"yyyy-MM-dd");}
        public String key(){return from+"_"+to;}
        public boolean contains(long t){return t>=start&&t<end;}
        /** ARR uses scheduled arrival. DEP is included if its passenger window
         * [scheduled - lead, max(scheduled, estimated departure)) overlaps this shift.
         * Delay may prolong handling, but does not postpone assumed check-in opening. */
        public boolean includesFlight(boolean arrival,long scheduled,Long estimated){
            if(arrival)return contains(scheduled);
            long passengerStart=scheduled-lead;
            long passengerEnd=estimated==null?scheduled:Math.max(scheduled,estimated);
            return passengerStart<end&&passengerEnd>start;
        }
    }
    public static Window window(long now,boolean next){
        return window(now,next,SHIFT_START_HOUR*60+SHIFT_START_MINUTE,SHIFT_END_HOUR*60);
    }
    public static Window window(long now,boolean next,int startMin,int endMin){
        return window(now,next,startMin,endMin,120);
    }
    public static Window window(long now,boolean next,int startMin,int endMin,int minutes){
        if(minutes<15||minutes>360)throw new IllegalArgumentException();
        if(startMin<0||endMin<0||startMin>=1440||endMin>=1440)throw new IllegalArgumentException();
        Calendar c=Calendar.getInstance(TZ,Locale.US);
        c.setTimeInMillis(now);
        c.set(Calendar.HOUR_OF_DAY,0);
        c.set(Calendar.MINUTE,0);
        c.set(Calendar.SECOND,0);
        c.set(Calendar.MILLISECOND,0);
        long today=c.getTimeInMillis(),day=1440*MINUTE;
        long start=today+startMin*MINUTE,end=today+endMin*MINUTE;
        // Before handover show the remaining morning. In a gap show the upcoming shift.
        if(now<start && now<end && !next)return new Window(now,end,minutes*MINUTE);
        long shift=next && (now>=start || now>=end)?day:0;
        return new Window(start+shift,end+day+shift,minutes*MINUTE);
    }
    // Sweep half-open windows. Simultaneous starts and ends are combined.
    public static final class Outlook {
        public final int[] openings=new int[3];
        private final TreeMap<Long,Integer> edges=new TreeMap<>();
        private void edge(long at,int delta){
            Integer n=edges.get(at);
            edges.put(at,(n==null?0:n)+delta);
        }
        public void add(Window w,long now,boolean arrival,long scheduled,Long estimated,State state){
            add(w,now,arrival,scheduled,estimated,state,false);
        }
        public void add(Window w,long now,boolean arrival,long scheduled,Long estimated,State state,boolean atGate){
            if(!state.isOpen()||!w.includesFlight(arrival,scheduled,estimated))return;
            long eta=estimated==null?scheduled:estimated;
            long start=arrival?eta:scheduled-w.lead;
            long end=arrival?eta+30*MINUTE:Math.max(scheduled,eta);
            if(!arrival&&!atGate&&state==State.REMAINING&&start>now&&start>=w.start){
                for(int i=0;i<3;i++)if(start-now<=(i+1)*30*MINUTE)openings[i]++;
            }
            start=Math.max(start,Math.max(now,w.start));
            end=Math.min(end,w.end);
            if(start<end){edge(start,1);edge(end,-1);}
        }
        public long[] peak(){
            long start=0,end=0,prev=0;
            int active=0,max=0;
            for(Map.Entry<Long,Integer> point:edges.entrySet()){
                long t=point.getKey();
                if(active>max){max=active;start=prev;end=t;}
                else if(active==max&&active>0&&prev==end)end=t;
                active+=point.getValue();
                prev=t;
            }
            return new long[]{max,start,end};
        }
    }
    public enum State {
        REMAINING, COUNTER_OPEN, BOARDING, LAST_CALL, GATE_CLOSED, COMPLETED, CANCELLED, DIVERTED;
        public boolean isOpen(){return this==REMAINING||this==COUNTER_OPEN||this==BOARDING||this==LAST_CALL;}
    }
    public static final class Counts {
        public int remaining,counterOpen,boarding,lastCall,completed,cancelled,diverted;
        public void add(State state){switch(state){
            case REMAINING:remaining++;break;case COUNTER_OPEN:counterOpen++;break;case BOARDING:boarding++;break;
            case LAST_CALL:lastCall++;break;case GATE_CLOSED:break; // excluded from all counters
            case COMPLETED:completed++;break;case CANCELLED:cancelled++;break;case DIVERTED:diverted++;break;
        }}
        public int open(){return remaining+counterOpen+boarding+lastCall;}
        public int total(){return remaining+completed+cancelled+diverted;}
    }
    public static final class Status {
        public final String remark,phase;public final int color;public final State state;public final boolean overdue,delayed,actualUnconfirmed;
        public String displayLabel(){
            if(!remark.trim().isEmpty())return remark;
            return delayed?"Delayed":overdue?"Overdue":"Scheduled";
        }
        Status(String r,String p,int c,State s,boolean o,boolean d,boolean a){remark=r;phase=p;color=c;state=s;overdue=o;delayed=d;actualUnconfirmed=a;}
    }
    public static Status status(String raw,boolean arrival,long scheduled,Long estimated,Long actual,long now){
        String r=raw==null?"":raw; String k=r.trim().toUpperCase(Locale.ROOT).replaceAll("\\s+", " "); int color=0xff6d7598;
        boolean explicitDelay=k.equals("DELAYED")||k.matches("[0-9]+:[0-5][0-9] HRS? DELAYED");
        // TAV palette for known remarks; app-defined FINAL CALL alias and amber delay badge.
        switch(k){case "LANDED":case "BOARDING":case "FINAL CALL":case "LAST CALL":color=0xffff0000;break;case "ON TIME":color=0xffffa500;break;case "DEPARTED":color=0xff7fa030;break;case "GO TO GATE":color=0xff0089fe;break;case "COUNTER OPEN":color=0xff6f58e7;break;}
        State state=State.REMAINING;String phase="Unknown";
        switch(k){
            case "CANCELLED":case "CANCELED":state=State.CANCELLED;phase="Cancelled";break;
            case "DIVERTED":state=State.DIVERTED;phase="Diverted";break;
            case "LANDED":if(arrival){state=State.COMPLETED;phase="Completed";}break;
            case "DEPARTED":case "TAKEN OFF":if(!arrival){state=State.COMPLETED;phase="Completed";}break;
            case "ON TIME":phase="Scheduled";break;case "COUNTER OPEN":state=State.COUNTER_OPEN;phase="Check-in";break;
            case "GO TO GATE":phase="Proceed to gate";break;case "BOARDING":state=State.BOARDING;phase="Boarding";break;
            case "FINAL CALL":case "LAST CALL":state=State.LAST_CALL;phase="Final boarding call";break;case "GATE CLOSED":state=State.GATE_CLOSED;phase="Awaiting departure";break;
            case "DELAYED":phase="Delayed";break;
        }
        if(explicitDelay){phase="Delayed";color=0xffc98420;}
        long effective=estimated==null?scheduled:estimated;
        // ATAD has not been live-audited: never silently remove a flight solely on its basis.
        return new Status(r,phase,color,state,state.isOpen()&&effective<now, explicitDelay||(estimated!=null&&estimated>scheduled),state.isOpen()&&actual!=null);
    }
}
