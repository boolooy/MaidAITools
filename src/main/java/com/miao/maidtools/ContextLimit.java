package com.miao.maidtools;

final class ContextLimit {
    static String limit(String text,int size){
        if(text.codePointCount(0,text.length())<=size)return text;
        int end=text.offsetByCodePoints(0,size-1);
        int split=Math.max(text.lastIndexOf('。',end-1),Math.max(text.lastIndexOf('；',end-1),text.lastIndexOf('\n',end-1)));
        return text.substring(0,split>size/3?split+1:end)+"…";
    }
}
