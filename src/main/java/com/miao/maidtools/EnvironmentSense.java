package com.miao.maidtools;

import java.util.ArrayDeque;
import java.util.EnumMap;

/** Server game ticks, sampled every five ticks. No world references or navigation commands. */
final class EnvironmentSense {
    enum Event { RAIN, SNOW, STORM, CLEAR, WALK, JUMP, WADE, SWIM, SHORE, NIGHT, DAWN }
    enum Sky { COVERED, DRY, RAIN, SNOW, STORM }
    private final EnumMap<Event,Long> cooldown=new EnumMap<>(Event.class);
    private final EnumMap<Event,Long> pending=new EnumMap<>(Event.class);
    private final ArrayDeque<Long> jumps=new ArrayDeque<>();
    private long lastSample=-1, next, lastStep, wetStart=-1, dryStart=-1, skySince;
    private int walked, submerged;
    private double x,y,z,distance;
    private boolean waded, swam, night;
    private Sky sky, reportedSky;

    void jump(long now) {
        while(!jumps.isEmpty() && now-jumps.getFirst()>160) jumps.removeFirst();
        if(!jumps.isEmpty() && now-jumps.getLast()<5) return;
        jumps.addLast(now);
        if(jumps.size()>=4) { offer(Event.JUMP,now,100); jumps.clear(); }
    }

    private void offer(Event event,long now,int lifetime) {
        if(now>=cooldown.getOrDefault(event,0L)) pending.putIfAbsent(event,now+lifetime);
    }

    void sample(long now,double px,double py,double pz,boolean ground,boolean wet,boolean under,Sky weather,boolean dark) {
        double dx=px-x,dy=py-y,dz=pz-z;
        double step=Math.sqrt(dx*dx+dz*dz);
        if(lastSample<0 || now-lastSample>10 || now<lastSample || step>4 || Math.abs(dy)>4) {
            pending.clear(); jumps.clear(); walked=0; distance=0; wetStart=dryStart=-1;
            submerged=0; waded=swam=false; night=dark; sky=weather; skySince=now; reportedSky=null;
        } else if(ground && !wet && step>0.12) {
            walked+=(int)(now-lastSample); distance+=step; lastStep=now;
            if(walked>=900 && distance>=100) {
                offer(Event.WALK,now,160); walked=0; distance=0;
            }
        } else if(wet || now-lastStep>80) {walked=0; distance=0;}
        lastSample=now; x=px; y=py; z=pz;
        if(wet) {
            pending.remove(Event.SHORE); pending.remove(Event.WALK); pending.remove(Event.JUMP);
            dryStart=-1;
            if(wetStart<0) wetStart=now;
            submerged=under?submerged+5:0;
            if(!waded && now-wetStart>=40) {
                waded=true;
                if(!under) offer(Event.WADE,now,160);
            }
            if(!swam && submerged>=60) {swam=true;pending.remove(Event.WADE);offer(Event.SWIM,now,160);}
            if(!under) pending.remove(Event.SWIM);
        } else {
            pending.remove(Event.WADE);pending.remove(Event.SWIM);submerged=0;
            if(dryStart<0) dryStart=now;
            if(wetStart>=0 && now-dryStart>=15 && ground) {
                if(waded && dryStart-wetStart>=100) offer(Event.SHORE,now,140);
                wetStart=-1;waded=swam=false;
            }
        }
        if(weather!=sky) {
            sky=weather; skySince=now;
            pending.remove(Event.RAIN);pending.remove(Event.SNOW);pending.remove(Event.STORM);pending.remove(Event.CLEAR);
        }
        if(now-skySince>=40 && sky!=reportedSky) {
            switch(sky) {
                case RAIN -> offer(Event.RAIN,now,300);
                case SNOW -> offer(Event.SNOW,now,300);
                case STORM -> offer(Event.STORM,now,300);
                case DRY -> {
                    if(reportedSky==Sky.RAIN || reportedSky==Sky.STORM || reportedSky==Sky.SNOW) offer(Event.CLEAR,now,200);
                }
                case COVERED -> { }
            }
            reportedSky=sky;
        }
        if(night!=dark) {
            night=dark;pending.remove(Event.NIGHT);pending.remove(Event.DAWN);
            if(sky==Sky.DRY) offer(dark?Event.NIGHT:Event.DAWN,now,240);
        }
        if(sky!=Sky.DRY) {pending.remove(Event.NIGHT);pending.remove(Event.DAWN);}
    }

    Event take(long now) {
        if(now<next) return null;
        Event best=null;
        for(var entry:pending.entrySet()) {
            if(entry.getValue()<=now) continue;
            if(best==null || entry.getValue()<pending.get(best)) best=entry.getKey();
        }
        pending.clear();
        if(best!=null) {
            next=now+160;
            cooldown.put(best,now+switch(best) {
                case WALK, NIGHT, DAWN -> 2400;
                case RAIN, SNOW, STORM, CLEAR -> 1800;
                default -> 900;
            });
        }
        return best;
    }
}
