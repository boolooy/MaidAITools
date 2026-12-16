package com.miao.maidtools;

import java.util.*;

/** Minimum set cover: every dry soil cell must be covered by a retained water hole. */
final class Irrigation {
    private final List<BitSet> covers;
    private final Map<BitSet,Integer> visited = new HashMap<>();
    private List<Integer> best;
    private int budget = 40000;

    private Irrigation(List<BitSet> covers) { this.covers = covers; }

    static List<Integer> minimum(BitSet dry,List<BitSet> covers) {
        var search = new Irrigation(covers);
        search.solve(dry,new ArrayList<>());
        return search.best;
    }

    private void solve(BitSet left,ArrayList<Integer> holes) {
        if(left.isEmpty()) { if(best==null || holes.size()<best.size()) best=List.copyOf(holes); return; }
        if(--budget<0) throw new IllegalArgumentException("地形过于复杂，请分成两片圈选。");
        Integer previous=visited.get(left);
        if(previous!=null && previous<=holes.size()) return;
        visited.put(left,holes.size());
        Map<BitSet,Integer> distinct=new LinkedHashMap<>();
        int max=0;
        for(int i=0;i<covers.size();i++) {
            BitSet gain=(BitSet)covers.get(i).clone(); gain.and(left);
            if(!gain.isEmpty()) { distinct.putIfAbsent(gain,i); max=Math.max(max,gain.cardinality()); }
        }
        if(max==0 || best!=null && holes.size()+(left.cardinality()+max-1)/max>=best.size())return;
        int pivot=-1, fewest=Integer.MAX_VALUE;
        for(int cell=left.nextSetBit(0);cell>=0;cell=left.nextSetBit(cell+1)) {
            int count=0;
            for(var gain:distinct.keySet()) if(gain.get(cell) && ++count>=fewest)break;
            if(count==0)return;
            if(count<fewest){fewest=count;pivot=cell;}
        }
        final int required=pivot;
        var options=distinct.keySet().stream().filter(g->g.get(required))
                .sorted(Comparator.comparingInt(BitSet::cardinality).reversed()).toList();
        var tried=new ArrayList<BitSet>();
        for(var gain:options){
            boolean dominated=false;
            for(var larger:tried){var diff=(BitSet)gain.clone();diff.andNot(larger);if(diff.isEmpty()){dominated=true;break;}}
            if(dominated)continue;
            tried.add(gain);
            var rest=(BitSet)left.clone(); rest.andNot(gain);
            holes.add(distinct.get(gain)); solve(rest,holes); holes.removeLast();
            if(best!=null && holes.size()+(left.cardinality()+max-1)/max>=best.size())break;
        }
    }
}
