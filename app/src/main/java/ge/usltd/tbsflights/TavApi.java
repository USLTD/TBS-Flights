package ge.usltd.tbsflights;

import org.json.*;
import android.util.Xml;
import org.xmlpull.v1.XmlPullParser;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

final class TavApi {
    // TAV Mobile's app-wide PublicApiHeader key, not an account credential.
    static final String PUBLIC_KEY = "e0938c16afb1c3500843a29bab314d8b";
    static final String ENDPOINT="https://flightinfo.tavtechnologies.aero/flights";
    static String text(JSONObject obj,String key){return obj==null||obj.isNull(key)?"":obj.optString(key,"");}
    static String soap(String leg,FlightLogic.Window w){
        if(!"ARR".equals(leg)&&!"DEP".equals(leg))throw new IllegalArgumentException("Invalid direction");
        return "<soapenv:Envelope xmlns:soapenv=\"http://schemas.xmlsoap.org/soap/envelope/\" xmlns:ser=\"http://services.ws.fi.tav.aero\"><soapenv:Header/><soapenv:Body><ser:getList><code>TBS</code><flightType></flightType><flightLeg>"+leg+"</flightLeg><minStad>"+FlightLogic.fmt(w.start,"dd.MM.yyyy")+" 00:00</minStad><maxStad>"+FlightLogic.fmt(w.end+FlightLogic.CHECK_IN_LEAD-1,"dd.MM.yyyy")+" 23:59</maxStad><airlineIataCode></airlineIataCode><flightNumber></flightNumber></ser:getList></soapenv:Body></soapenv:Envelope>";
    }
    static JSONObject fetch(String leg,FlightLogic.Window w)throws Exception{
        HttpURLConnection conn=(HttpURLConnection)new URL(ENDPOINT).openConnection();
        try{
            conn.setInstanceFollowRedirects(false);conn.setConnectTimeout(15000);conn.setReadTimeout(20000);conn.setUseCaches(false);
            conn.setRequestMethod("POST");conn.setRequestProperty("Authorization","Token "+PUBLIC_KEY);conn.setRequestProperty("Accept","application/json");conn.setRequestProperty("Cache-Control","no-cache");conn.setRequestProperty("Content-Type","application/json; charset=utf-8");
            byte[] body=new JSONObject().put("soapData",soap(leg,w)).toString().getBytes(StandardCharsets.UTF_8);conn.setDoOutput(true);conn.setFixedLengthStreamingMode(body.length);
            try(OutputStream out=conn.getOutputStream()){out.write(body);}
            int code=conn.getResponseCode();if(code!=200)throw new IOException("TAV HTTP "+code);
            try(InputStream in=conn.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
                byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1){if(out.size()+n>8*1024*1024)throw new IOException("Response too large");out.write(buf,0,n);}return decode(new JSONObject(new String(out.toByteArray(),StandardCharsets.UTF_8)),leg,w);
            }
        }finally{conn.disconnect();}
    }
    static String unwrap(String xml)throws Exception{
        // Pull parser, no DTDs or external entities. Handles escaped text and CDATA.
        if(xml.toUpperCase(Locale.ROOT).contains("<!DOCTYPE"))throw new IOException("Unexpected XML DTD");
        XmlPullParser p=Xml.newPullParser();p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES,true);p.setInput(new StringReader(xml));
        for(int e=p.getEventType();e!=XmlPullParser.END_DOCUMENT;e=p.next())if(e==XmlPullParser.START_TAG&&"return".equals(p.getName()))return p.nextText();
        throw new IOException("Missing SOAP return");
    }
    static JSONObject decode(JSONObject outer,String leg,FlightLogic.Window w)throws Exception{
        if(!Boolean.TRUE.equals(outer.opt("result")))throw new IOException("TAV result not true");Object data=outer.opt("data");
        JSONObject payload;if(data instanceof JSONObject)payload=(JSONObject)data;else if(data instanceof String){String s=((String)data).trim();payload=new JSONObject(s.startsWith("<")?unwrap(s):s);}else throw new IOException("Missing TAV data");
        Object rows=payload.opt("flights");if(rows instanceof JSONObject)payload.put("flights",new JSONArray().put(rows));
        validate(payload,leg,w);return payload;
    }
    static void validate(JSONObject payload,String leg,FlightLogic.Window w)throws Exception{
        JSONArray a=payload.getJSONArray("flights");String expected="ARR".equals(leg)?"ARRIVAL":"DEPARTURE";
        for(int i=0;i<a.length();i++){JSONObject f=a.getJSONObject(i);if(!expected.equals(text(f,"flightLeg")))throw new IOException("Unexpected direction");Long t=FlightLogic.stamp(text(f,"stad"));if(t==null)throw new IOException("Missing/invalid scheduled timestamp");String day=FlightLogic.fmt(t,"yyyy-MM-dd");if(day.compareTo(w.from)<0||day.compareTo(w.to)>0)throw new IOException("Out-of-range flight");}
    }
}
