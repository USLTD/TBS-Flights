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
    static SimpleDateFormat format(String pattern){ SimpleDateFormat f=new SimpleDateFormat(pattern,Locale.US); f.setTimeZone(TZ); f.setLenient(false); return f; }
    public static String fmt(long t,String pattern){return format(pattern).format(new Date(t));}
    public static Long stamp(String raw){
        if(raw==null||raw.trim().isEmpty())return null;
        String s=raw.trim(); String p=s.matches("\\d{2}\\.\\d{2}\\.\\d{4} \\d{2}:\\d{2}")?"dd.MM.yyyy HH:mm":s.matches("\\d{2}\\.\\d{2}\\.\\d{4} \\d{2}:\\d{2}:\\d{2}")?"dd.MM.yyyy HH:mm:ss":null;
        if(p==null)return null; ParsePosition pos=new ParsePosition(0); Date d=format(p).parse(s,pos); return d!=null&&pos.getIndex()==s.length()?d.getTime():null;
    }
    public static final long DAY=1440*MINUTE;
    // Tbilisi duty dates are represented by local midnight. The official
    // exchange is independent of the passenger processing cutoff.
    public static final long EXCHANGE=600*MINUTE;
    public static long midnight(long time){
        Calendar c=Calendar.getInstance(TZ,Locale.US);
        c.setTimeInMillis(time);c.set(Calendar.HOUR_OF_DAY,0);c.set(Calendar.MINUTE,0);
        c.set(Calendar.SECOND,0);c.set(Calendar.MILLISECOND,0);return c.getTimeInMillis();
    }
    public static long dutyDate(long now){return midnight(now-EXCHANGE);}
    public static final class Roster {
        public final long anchor,first,last;
        public final int sector,away;
        public Roster(long anchor,int sector,long first,long last,int away){
            if(sector<1||sector>4||away<0||away>4||(away!=0&&(last<first||first<=anchor)))throw new IllegalArgumentException();
            this.anchor=anchor;this.sector=sector;this.first=first;this.last=last;this.away=away;
        }
        private int normal(long date){
            long n=(date-anchor)/DAY+sector-1;
            return 1+(int)((n%4+4)%4);
        }
        private int step(int current,int skip){
            int candidate=current%4+1;
            return candidate==skip?candidate%4+1:candidate;
        }
        public int at(long date){
            if(away==0||date<first)return normal(date);
            int active=step(normal(first-DAY),away);
            int steps=(int)(((Math.min(date,last)-first)/DAY)%3);
            while(steps-->0)active=step(active,away);
            return 1+(int)((active-1+(date>last?(date-last)/DAY:0))%4);
        }
        public long next(long date,int mine){
            if(mine<1||mine>4)throw new IllegalArgumentException();
            long d=date+DAY;
            while(at(d)!=mine)d=mine==away&&d>=first&&d<=last?last+DAY:d+DAY;
            return d;
        }
    }
    public static final class Window {
        public final long start,end,lead,date,handling,lastOpening,queryEnd;
        public final String from,to;
        Window(long date,int startMin,int endMin,long lead){
            this(date+EXCHANGE,date+DAY+EXCHANGE,lead,date+startMin*MINUTE,date+DAY+(endMin+1)*MINUTE);
        }
        private Window(long start,long end,long lead,long handling,long lastOpening){
            this.start=start;this.end=end;this.lead=lead;date=start-EXCHANGE;
            this.handling=handling;this.lastOpening=lastOpening;
            queryEnd=Math.max(end,lastOpening+lead);
            from=fmt(date,"yyyy-MM-dd");to=fmt(queryEnd-1,"yyyy-MM-dd");
        }
        Window withLead(long minutesMs){return new Window(start,end,minutesMs,handling,lastOpening);}
        Window through(Window second){return new Window(start,second.end,lead,handling,second.lastOpening);}
        public String key(){return from+"_"+to;}
        public boolean contains(long t){return t>=start&&t<end;}
        public boolean includesFlight(boolean arrival,long scheduled,Long estimated){
            return includesFlight(arrival,scheduled,estimated,lead);
        }
        public boolean includesFlight(boolean arrival,long scheduled,Long estimated,long offset){
            if(arrival)return contains(scheduled);
            long passengerEnd=estimated==null?scheduled:Math.max(scheduled,estimated);
            return scheduled-offset<lastOpening&&passengerEnd>handling;
        }
    }
    public static Window window(long now,boolean next){return window(now,next,590,590,120);}
    public static Window window(long now,boolean next,int startMin,int endMin){return window(now,next,startMin,endMin,120);}
    public static Window window(long now,boolean next,int startMin,int endMin,int minutes){
        return forDate(dutyDate(now)+(next?DAY:0),startMin,endMin,minutes);
    }
    public static Window forDate(long date,int startMin,int endMin,int minutes){
        if(minutes<15||minutes>360||startMin<0||endMin<0||startMin>=1440||endMin>=1440)throw new IllegalArgumentException();
        return new Window(date,startMin,endMin,minutes*MINUTE);
    }
    // Sweep half-open windows. Simultaneous starts and ends are combined.
    public static final class Outlook {
        private final int arrivalMinutes;
        public Outlook(){this(30);}
        public Outlook(int minutes){arrivalMinutes=minutes;}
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
            long end=arrival?eta+arrivalMinutes*MINUTE:Math.max(scheduled,eta);
            if(!arrival&&!atGate&&state==State.REMAINING&&start>now&&start>=w.handling){
                for(int i=0;i<3;i++)if(start-now<=(i+1)*30*MINUTE)openings[i]++;
            }
            start=Math.max(start,Math.max(now,Math.min(w.handling,w.start)));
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
