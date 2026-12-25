package local.family.vault;

import android.content.Context;
import android.graphics.*;
import android.view.View;

/** Small native line icons. Drawn from vectors; no screenshot assets. */
final class VaultIcon extends View {
    final String name; final int color;
    final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    VaultIcon(Context c,String name,int color){super(c);this.name=name;this.color=color;setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);}
    void line(Canvas c,float a,float b,float d,float e){c.drawLine(a,b,d,e,paint);}
    void path(Canvas c,float... xy){Path p=new Path();p.moveTo(xy[0],xy[1]);for(int i=2;i<xy.length;i+=2)p.lineTo(xy[i],xy[i+1]);c.drawPath(p,paint);}
    @Override protected void onDraw(Canvas c){
        super.onDraw(c);float scale=Math.min(getWidth(),getHeight())/24f;
        c.save();c.translate((getWidth()-24*scale)/2f,(getHeight()-24*scale)/2f);c.scale(scale,scale);
        paint.setColor(color);paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(1.7f);
        paint.setStrokeCap(Paint.Cap.ROUND);paint.setStrokeJoin(Paint.Join.ROUND);
        switch(name){
            case "lock":
                c.drawRoundRect(5,10,19,21,2,2,paint);c.drawArc(8,3,16,17,180,180,false,paint);
                line(c,12,14,12,17);break;
            case "gear":
                c.drawCircle(12,12,4,paint);c.drawCircle(12,12,8,paint);
                for(int i=0;i<8;i++){double a=i*Math.PI/4;line(c,12+(float)Math.cos(a)*8,12+(float)Math.sin(a)*8,12+(float)Math.cos(a)*10.5f,12+(float)Math.sin(a)*10.5f);}break;
            case "search":c.drawCircle(10,10,6.5f,paint);line(c,15,15,21,21);break;
            case "upload":path(c,8,7,12,3,16,7);line(c,12,3,12,16);path(c,4,14,4,21,20,21,20,14);break;
            case "plus":line(c,6,12,18,12);line(c,12,6,12,18);break;
            case "back":path(c,13,4,5,12,13,20);line(c,5,12,21,12);break;
            case "chevron":path(c,9,6,15,12,9,18);break;
            case "left":path(c,15,6,9,12,15,18);break;
            case "home":path(c,3,11,12,3,21,11);path(c,6,9,6,21,10,21,10,15,14,15,14,21,18,21,18,9);break;
            case "share":c.drawCircle(5,12,2.6f,paint);c.drawCircle(19,5,2.6f,paint);c.drawCircle(19,19,2.6f,paint);line(c,7.5f,11,16.5f,6);line(c,7.5f,13,16.5f,18);break;
            case "document":path(c,6,3,15,3,19,7,19,21,6,21,6,3);path(c,15,3,15,7,19,7);line(c,9,12,16,12);line(c,9,15,16,15);line(c,9,18,14,18);break;
            case "leaf":
                paint.setStrokeWidth(.7f);line(c,5,23,18,2);
                float[][] stems={{8,18,1,10},{11,13,4,4},{14,9,21,8},{6,21,16,20},{16,6,21,1}};
                for(float[] s:stems){line(c,s[0],s[1],s[2],s[3]);float mx=(s[0]+s[2])/2,my=(s[1]+s[3])/2;
                  Path leaf=new Path();leaf.moveTo(s[0],s[1]);leaf.quadTo(mx-3,my-2,s[2],s[3]);leaf.quadTo(mx+3,my+2,s[0],s[1]);paint.setStyle(Paint.Style.FILL);paint.setColor(0xffa6aa81);c.drawPath(leaf,paint);paint.setStyle(Paint.Style.STROKE);paint.setColor(color);}
                break;
        }
        c.restore();
    }
}
