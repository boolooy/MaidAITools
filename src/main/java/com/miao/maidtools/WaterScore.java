package com.miao.maidtools;

final class WaterScore {
    // Prefer a reachable bank in the travel direction; only cross open water in short stages.
    static double rank(boolean water,double distance,double ahead,double flow){
        double current=Math.clamp(flow,-1,1);
        return water ? 16+Math.abs(distance-8)+2*(distance-ahead)-3*current
                : distance-.72*ahead-3*current;
    }
}
