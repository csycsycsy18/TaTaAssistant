package com.tataassistant.app.scan;

/** Find two mirrored, dark-outlined white chevrons in the detail portrait. */
public final class ArrowPair {
    public interface Reader { int at(int x,int y); }
    public static float[] locate(int w,int h,Reader px) {
        if(w<240 || h<w) return null;
        int step=Math.max(1,w/420), cols=(int)(w*.16)/step, top=(int)(h*.23);
        int rows=((int)(h*.48)-top)/step;
        int[][] points=new int[2][];
        for(int side=0;side<2;side++){
            byte[] mask=new byte[cols*rows];
            for(int y=0;y<rows;y++)for(int x=0;x<cols;x++){
                int c=px.at(side==0?x*step:w-1-x*step,top+y*step);
                int r=(c>>16)&255,g=(c>>8)&255,b=c&255;
                mask[y*cols+x]=(byte)(Math.min(r,Math.min(g,b))>188?1:Math.max(r,Math.max(g,b))<110?-1:0);
            }
            int[] q=new int[mask.length];
            int[] delta={1,-1,cols,-cols};
            for(int p=0;p<mask.length;p++){
                if(mask[p]!=1)continue;
                q[0]=p;mask[p]=2;
                int n=1,l=cols,r=0,t=rows,b=0;
                for(int k=0;k<n;k++){
                    int j=q[k],x=j%cols,y=j/cols;
                    l=Math.min(l,x);r=Math.max(r,x);t=Math.min(t,y);b=Math.max(b,y);
                    for(int d:delta){
                        int m=j+d;
                        if(m>=0&&m<mask.length&&mask[m]==1&&Math.abs(x-m%cols)<=1){
                            mask[m]=2;q[n++]=m;
                        }
                    }
                }
                int a=r-l+1,z=b-t+1;
                if(a*step<w*.023||a*step>w*.085||z<a*1.05||z>a*1.95||n<a*z*.35||n>a*z*.83||l<2||r>=cols-2||t<2||b>=rows-2)continue;
                // In edge-relative coordinates the middle points toward x=0.
                int tip=0,ends=0,outline=0;
                for(int y=t;y<=b;y++){
                    int x=l;
                    while(x<=r&&mask[y*cols+x]!=2)x++;
                    if(x>r)continue;
                    if(mask[y*cols+x-2]==-1||mask[y*cols+x-1]==-1)outline++;
                    if(Math.abs(y-(t+b)/2)<=z*.14&&x-l<a*.24)tip++;
                    if((y-t<z*.22||b-y<z*.22)&&x-l>a*.28)ends++;
                }
                if(tip<z*.15||ends<z*.23||outline<z*.52)continue;
                if(points[side]!=null)return null;
                points[side]=new int[]{(l+r)*step/2,top+(t+b)*step/2,z*step};
            }
            if(points[side]==null)return null;
        }
        int[] l=points[0],r=points[1];
        if(Math.abs(l[0]-r[0])>w*.025||Math.abs(l[1]-r[1])>w*.018||Math.abs(l[2]-r[2])>w*.012)return null;
        return new float[]{1f-r[0]/(float)(w-1),r[1]/(float)(h-1)};
    }
}
