package ge.usltd.tbsflights;
public final class FlightLogicTest {
    static int checks;
    static void eq(Object actual,Object expected){checks++;if(!java.util.Objects.equals(actual,expected))throw new AssertionError("Expected "+expected+", got "+actual);}
    static long t(String s){return FlightLogic.stamp(s);}
    static void window(String now,boolean next,String start,String end){FlightLogic.Window w=FlightLogic.window(t(now),next);eq(w.start,t(start));eq(w.end,t(end));eq(w.contains(w.start),true);eq(w.contains(w.end),false);}
    public static void main(String[] args){
        eq(Ui.change("Gate","","100B"),"Gate assigned · 100B");
        eq(Ui.change("Gate","—","202"),"Gate assigned · 202");
        eq(Ui.change("Gate","102","104"),"Gate 102 → 104");
        eq(Ui.change("Gate","104",null),"Gate 104 → Not listed");
        eq(Ui.change("Gate","—"," - "),"");
        eq(Ui.change("Status","1:14 HRS DELAYED","GO TO GATE"),"Status 1:14 HRS DELAYED → GO TO GATE");
        eq(Ui.change("Actual","—","18/12 08:00"),"Actual · 18/12 08:00");
        Ui.ka=true;
        eq(Ui.change("Gate","","100B"),"გასასვლელი განისაზღვრა · 100B");
        eq(Ui.change("Gate","102","104"),"გასასვლელი 102 → 104");
        eq(Ui.change("Gate","104",""),"გასასვლელი 104 → მითითებული არ არის");
        Ui.ka=false;
        eq(Ui.route(true,"GYD"),"From GYD");eq(Ui.route(false,"TLV"),"To TLV");
        eq(Ui.route(false,""),"Departure");eq(Ui.route(true,null),"Arrival");
        Ui.ka=true;eq(Ui.route(true,"GYD"),"GYD-დან");eq(Ui.route(false,"TLV"),"TLV-ში");
        eq(Ui.tr("Arrivals"),"ჩამოფრენები");eq(Ui.tr("Departures"),"გაფრენები");Ui.ka=false;
        eq(Ui.duration(-75),"1h 15m");eq(Ui.duration(0),"0m");eq(Ui.duration(1500),"1d 1h");
        eq(Ui.countdown(1,0),"In 1m");eq(Ui.countdown(0,59999),"Due now");
        eq(Ui.countdown(0,60000),"Past 1m");eq(Ui.countdown(12900000,0),"In 3h 35m");
        Ui.ka=true;eq(Ui.duration(125),"2სთ 5წთ");Ui.ka=false;
        FlightLogic.Status saved=FlightLogic.status("ON TIME",false,0L,null,null,60000L);
        eq(saved.state,FlightLogic.State.REMAINING);eq(saved.overdue,true);eq(saved.displayLabel(),"ON TIME");
        window("07.12.2026 09:49",false,"06.12.2026 10:00","07.12.2026 10:00");
        window("07.12.2026 09:50",false,"06.12.2026 10:00","07.12.2026 10:00");
        window("07.12.2026 09:59",true,"07.12.2026 10:00","08.12.2026 10:00");
        window("07.12.2026 10:00",false,"07.12.2026 10:00","08.12.2026 10:00");
        window("07.12.2026 10:00",true,"08.12.2026 10:00","09.12.2026 10:00");
        window("31.12.2026 23:59",true,"01.01.2027 10:00","02.01.2027 10:00");
        long anchor=t("17.12.2026 00:00"),day=FlightLogic.DAY;
        FlightLogic.Roster standard=new FlightLogic.Roster(anchor,1,0,0,0);
        for(int i=-20;i<=20;i++)eq(standard.at(anchor+i*day),1+(i+20)%4);
        eq(standard.next(anchor-day,4),anchor+3*day);
        for(int omit=1;omit<=4;omit++){
            FlightLogic.Roster summer=new FlightLogic.Roster(anchor,1,anchor+4*day,anchor+33*day,omit);
            int prev=4;
            for(int n=4;n<=33;n++){
                int sec=summer.at(anchor+n*day);
                eq(sec!=omit,true);eq(sec!=prev,true);
                if(n>=7)eq(summer.at(anchor+(n-3)*day),sec);
                prev=sec;
            }
            eq(summer.at(anchor+34*day),1+prev%4);
            eq(summer.next(anchor+3*day,omit)>=anchor+34*day,true);
        }
        eq(FlightLogic.stamp("30.02.2026 10:00"),null);eq(FlightLogic.stamp("07.12.2026 24:00"),null);eq(FlightLogic.stamp("07.12.2026 10:00:60"),null);eq(FlightLogic.stamp("07.12.2026 10:00:01"),t("07.12.2026 10:00")+1000L);
        FlightLogic.Window night=FlightLogic.window(t("07.12.2026 18:00"),false,1080,360);
        eq(night.lastOpening,t("08.12.2026 06:01"));
        eq(night.includesFlight(false,t("08.12.2026 07:59"),null),true);
        eq(night.includesFlight(false,t("08.12.2026 08:00"),null),true);
        eq(FlightLogic.window(t("07.12.2026 10:00"),false,1080,360).handling,t("07.12.2026 18:00"));
        eq(FlightLogic.window(t("07.12.2026 10:00"),false,590,1380).to,"2026-12-09");
        FlightLogic.Counts arr=new FlightLogic.Counts(),dep=new FlightLogic.Counts();
        arr.add(FlightLogic.State.BOARDING);
        dep.add(FlightLogic.State.COUNTER_OPEN);
        dep.add(FlightLogic.State.LAST_CALL);
        dep.add(FlightLogic.State.GATE_CLOSED);
        eq(arr.counterOpen,0);eq(arr.lastCall,0);eq(arr.boarding,1);
        eq(dep.counterOpen,1);eq(dep.lastCall,1);eq(dep.boarding,0);eq(dep.total(),0);
        long base=t("16.12.2026 10:00"),m=60000;
        FlightLogic.Window custom=FlightLogic.window(base,false,590,1350,180);
        eq(custom.to,"2026-12-18");
        eq(custom.includesFlight(false,custom.lastOpening+180*m,null),false);
        eq(custom.includesFlight(false,custom.lastOpening+179*m,null),true);
        FlightLogic.Outlook outlook=new FlightLogic.Outlook();
        outlook.add(custom,base,false,base+210*m,null,FlightLogic.State.REMAINING);
        outlook.add(custom,base,false,base+240*m,null,FlightLogic.State.REMAINING);
        outlook.add(custom,base,false,base+250*m,null,FlightLogic.State.GATE_CLOSED);
        outlook.add(custom,base,true,base+40*m,null,FlightLogic.State.REMAINING);
        eq(java.util.Arrays.toString(outlook.openings),"[1, 2, 2]");
        eq(outlook.peak()[0],3L);eq(outlook.peak()[1],base+60*m);eq(outlook.peak()[2],base+70*m);
        long scheduled=t("07.12.2026 14:00"),now=t("07.12.2026 15:00");Long est=t("07.12.2026 14:30");
        String[] statuses={"ON TIME","COUNTER OPEN","GO TO GATE","BOARDING","LAST CALL","GATE CLOSED","LANDED","DEPARTED","DELAYED","CANCELLED","CANCELED","DIVERTED","Something new",""};
        int[] colors={0xffffa500,0xff6f58e7,0xff0089fe,0xffff0000,0xffff0000,0xff6d7598,0xffff0000,0xff7fa030,0xffc98420,0xff6d7598,0xff6d7598,0xff6d7598,0xff6d7598,0xff6d7598};
        for(int i=0;i<statuses.length;i++){boolean arrival=i==6;FlightLogic.Status s=FlightLogic.status(statuses[i],arrival,scheduled,est,now,now);eq(s.remark,statuses[i]);eq(s.color,colors[i]);eq(s.delayed,true);FlightLogic.State expected=(i==6||i==7)?FlightLogic.State.COMPLETED:(i==9||i==10)?FlightLogic.State.CANCELLED:i==11?FlightLogic.State.DIVERTED:i==1?FlightLogic.State.COUNTER_OPEN:i==3?FlightLogic.State.BOARDING:i==4?FlightLogic.State.LAST_CALL:i==5?FlightLogic.State.GATE_CLOSED:FlightLogic.State.REMAINING;eq(s.state,expected);eq(s.overdue,expected.isOpen());eq(s.actualUnconfirmed,expected.isOpen());}
        eq(FlightLogic.status("LAST CALL",false,scheduled,est,null,now).phase,"Final boarding call");eq(FlightLogic.status("GATE CLOSED",false,scheduled,null,null,now).phase,"Awaiting departure");eq(FlightLogic.status("BOARDING",false,scheduled,est,null,now).phase,"Boarding");eq(FlightLogic.status("NOT CANCELLED",false,scheduled,null,null,now).state,FlightLogic.State.REMAINING);eq(FlightLogic.status("",false,scheduled,null,null,now).phase,"Unknown");eq(FlightLogic.status("LANDED",false,scheduled,null,null,now).state,FlightLogic.State.REMAINING);eq(FlightLogic.status("DEPARTED",true,scheduled,null,null,now).state,FlightLogic.State.REMAINING);eq(FlightLogic.status("DELAYED",false,scheduled,null,null,now).delayed,true);
        FlightLogic.Counts c=new FlightLogic.Counts();for(FlightLogic.State state:FlightLogic.State.values())c.add(state);
        eq(c.remaining,1);eq(c.counterOpen,1);eq(c.boarding,1);eq(c.lastCall,1);eq(c.open(),4);eq(c.total(),4);
        for(FlightLogic.State state:FlightLogic.State.values())eq(state.isOpen(),state.ordinal()<=3);
        c.add(FlightLogic.status("  last call  ",false,scheduled,null,null,now).state);eq(c.lastCall,2);eq(c.remaining,1);eq(c.open(),5);
        FlightLogic.Counts zero=new FlightLogic.Counts();eq(zero.remaining,0);eq(zero.open(),0);eq(zero.total(),0);
        for(String status:new String[]{"COUNTER OPEN","BOARDING","LAST CALL"}){FlightLogic.Status a=FlightLogic.status(status,false,scheduled,est,now,now);eq(a.state.isOpen(),true);eq(a.overdue,true);eq(a.actualUnconfirmed,true);eq(a.state==FlightLogic.State.REMAINING,false);}
        FlightLogic.Counts checkinOnly=new FlightLogic.Counts();checkinOnly.add(FlightLogic.status("COUNTER OPEN",false,scheduled,null,null,now).state);
        eq(checkinOnly.remaining,0);eq(checkinOnly.counterOpen,1);eq(checkinOnly.open(),1);eq(checkinOnly.total(),0);
        c.add(FlightLogic.status(" counter open ",false,scheduled,null,null,now).state);eq(c.counterOpen,2);eq(c.remaining,1);eq(c.total(),4);eq(c.open(),6);
        FlightLogic.Window cutoff=FlightLogic.window(t("07.12.2026 10:00"),false);
        FlightLogic.Window next=FlightLogic.window(t("07.12.2026 10:00"),true);
        eq(cutoff.includesFlight(true,t("07.12.2026 09:59:59"),null),false);
        eq(cutoff.includesFlight(true,t("07.12.2026 10:00"),null),true);
        eq(cutoff.includesFlight(true,t("08.12.2026 09:59:59"),null),true);
        eq(cutoff.includesFlight(true,t("08.12.2026 10:00"),null),false);
        eq(cutoff.includesFlight(false,t("07.12.2026 09:50"),null),false);
        eq(cutoff.includesFlight(false,t("07.12.2026 09:50:01"),null),true);
        eq(cutoff.includesFlight(false,t("07.12.2026 09:30"),t("07.12.2026 10:15")),true);
        eq(cutoff.includesFlight(false,t("07.12.2026 09:30"),t("07.12.2026 09:50")),false);
        eq(cutoff.from,"2026-12-07");eq(cutoff.to,"2026-12-08");
        for(int lead:new int[]{15,90,120,180,360}){
            long flight=t("08.12.2026 09:50")+lead*m;
            eq(cutoff.includesFlight(false,flight,null,lead*m),true);
            eq(cutoff.includesFlight(false,flight+59000,null,lead*m),true);
            eq(cutoff.includesFlight(false,flight+m,null,lead*m),false);
            eq(next.includesFlight(false,flight,null,lead*m),true);
            eq(next.includesFlight(false,flight+m,null,lead*m),true);
        }
        eq(cutoff.includesFlight(false,t("08.12.2026 11:50"),t("08.12.2026 15:30")),true);
        eq(cutoff.includesFlight(false,t("08.12.2026 11:51"),t("08.12.2026 15:30")),false);
        eq(cutoff.includesFlight(false,t("08.12.2026 11:30"),null),true);
        eq(next.includesFlight(false,t("08.12.2026 11:30"),null),true);
        for(FlightLogic.State state:FlightLogic.State.values()){
            FlightLogic.Counts single=new FlightLogic.Counts();single.add(state);
            boolean excludedFromTotal=state==FlightLogic.State.COUNTER_OPEN||state==FlightLogic.State.BOARDING||state==FlightLogic.State.LAST_CALL||state==FlightLogic.State.GATE_CLOSED;
            eq(single.total(),excludedFromTotal?0:1);eq(single.remaining,state==FlightLogic.State.REMAINING?1:0);eq(single.open(),state.isOpen()?1:0);
        }
        eq(c.total()+c.counterOpen+c.boarding+c.lastCall,c.open()+c.completed+c.cancelled+c.diverted);
        for(String raw:new String[]{"GATE CLOSED"," gate closed ","Gate Closed"}){
            FlightLogic.Status gate=FlightLogic.status(raw,false,scheduled,est,now,now);
            eq(gate.state,FlightLogic.State.GATE_CLOSED);eq(gate.remark,raw);eq(gate.state.isOpen(),false);
            FlightLogic.Counts onlyGate=new FlightLogic.Counts();onlyGate.add(gate.state);
            eq(onlyGate.remaining,0);eq(onlyGate.total(),0);eq(onlyGate.open(),0);
            eq(onlyGate.counterOpen,0);eq(onlyGate.boarding,0);eq(onlyGate.lastCall,0);eq(onlyGate.completed,0);
            eq(onlyGate.cancelled,0);eq(onlyGate.diverted,0);
        }
        for(String raw:new String[]{"FINAL CALL"," final call ","Final Call","FINAL  CALL","LAST CALL"}){
            FlightLogic.Status call=FlightLogic.status(raw,false,scheduled,null,null,now);
            eq(call.state,FlightLogic.State.LAST_CALL);eq(call.remark,raw);eq(call.color,0xffff0000);
            FlightLogic.Counts onlyCall=new FlightLogic.Counts();onlyCall.add(call.state);
            eq(onlyCall.remaining,0);eq(onlyCall.total(),0);eq(onlyCall.lastCall,1);eq(onlyCall.open(),1);
        }
        for(String raw:new String[]{"1:59 HRS DELAYED","0:05 HR DELAYED","DELAYED","  12:30 hrs delayed  "}){
            FlightLogic.Status delay=FlightLogic.status(raw,false,scheduled,null,null,now);
            eq(delay.remark,raw);eq(delay.state,FlightLogic.State.REMAINING);eq(delay.phase,"Delayed");eq(delay.delayed,true);eq(delay.color,0xffc98420);
        }
        eq(FlightLogic.status("NOT DELAYED",false,scheduled,null,null,now).delayed,false);
        eq(FlightLogic.status("1:99 HRS DELAYED",false,scheduled,null,null,now).delayed,false);
        FlightLogic.Counts screenshot=new FlightLogic.Counts();for(int i=0;i<17;i++)screenshot.add(FlightLogic.State.REMAINING);for(int i=0;i<25;i++)screenshot.add(FlightLogic.State.COMPLETED);screenshot.add(FlightLogic.status("FINAL CALL",false,scheduled,null,null,now).state);
        eq(screenshot.remaining,17);eq(screenshot.total(),42);eq(screenshot.open(),18);eq(screenshot.lastCall,1);
        eq(FlightLogic.status("",true,scheduled,scheduled,null,scheduled-60000).displayLabel(),"Scheduled");
        eq(FlightLogic.status(" ",true,scheduled,est,null,scheduled-60000).displayLabel(),"Delayed");
        eq(FlightLogic.status(null,true,scheduled,null,null,now).displayLabel(),"Overdue");
        eq(FlightLogic.status("GO TO GATE",false,scheduled,est,null,now).displayLabel(),"GO TO GATE");
        eq(FlightLogic.logoName("G9.gif","3L"),"G9.png");
        eq(FlightLogic.logoName("https://mobileapp.tavitlab.com/airlines/BT.GIF",""),"BT.png");
        eq(FlightLogic.logoName("http://mobileapp.tavitlab.com/airlines-new/TK.png",""),"TK.png");
        eq(FlightLogic.logoName(null,"fz"),"FZ.png");
        eq(FlightLogic.logoName("","3L"),"3L.png");
        eq(FlightLogic.logoName("../bad.png",""),"");
        eq(FlightLogic.logoName("https://example.org/logo.png","G9"),"G9.png");
        eq(FlightLogic.logoName("x.png?y","/x"),"");
        System.out.println("Passed "+checks+" status/date assertions");
    }
}
