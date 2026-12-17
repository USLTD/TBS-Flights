package ge.usltd.tbsflights;
import org.json.JSONObject;
final class Flight {
    final String type,reg; final int seats;
    final String code,logo,key,number,airline,route,city,cityEn,remark,gate,checkin,carousel;final boolean arrival;final long scheduled;final Long estimated,actual;final boolean badOptionalTime;
    Flight(JSONObject f){
        arrival="ARRIVAL".equals(TavApi.text(f,"flightLeg"));scheduled=FlightLogic.stamp(TavApi.text(f,"stad"));String e=TavApi.text(f,"etad"),a=TavApi.text(f,"atad");estimated=FlightLogic.stamp(e);actual=FlightLogic.stamp(a);badOptionalTime=(!e.trim().isEmpty()&&estimated==null)||(!a.trim().isEmpty()&&actual==null);
        type=TavApi.text(f,"aircraftType").isEmpty()?TavApi.text(f,"acType"):TavApi.text(f,"aircraftType");
        reg=TavApi.text(f,"registration").isEmpty()?TavApi.text(f,"tailNumber"):TavApi.text(f,"registration");
        int count=f.optInt("seatCount");seats=count>=1&&count<=1000?count:0;
        code=TavApi.text(f,"airlineIata");String n=TavApi.text(f,"flightNumber");logo=FlightLogic.logoName(TavApi.text(f,"airlineImage"),code);number=n.startsWith(code)?n:code+n;airline=TavApi.text(f,"airlineName");remark=TavApi.text(f.optJSONObject("remark"),"remarkEn");gate=TavApi.text(f,"gate");checkin=TavApi.text(f,"checkin");carousel=TavApi.text(f,"carousel");
        JSONObject path=f.optJSONObject("path");String side=arrival?"origin":"destination";JSONObject point=path==null?null:path.optJSONObject(side);route=TavApi.text(point,side+"Iata");cityEn=TavApi.text(point,side+"En");String ka=TavApi.text(point,side+"Ka");city=Ui.ka&&!ka.isEmpty()?ka:cityEn;String id=TavApi.text(f,"afskey");key=(arrival?"ARR":"DEP")+"|"+(id.isEmpty()?number+"|"+scheduled+"|"+route:id);
    }
    FlightLogic.Status status(long now){return FlightLogic.status(remark,arrival,scheduled,estimated,actual,now);}
}
