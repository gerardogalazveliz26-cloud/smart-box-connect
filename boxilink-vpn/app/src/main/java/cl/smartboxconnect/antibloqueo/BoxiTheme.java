package cl.smartboxconnect.antibloqueo;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.view.View;
import java.io.InputStream;

/** Code-native frames and controls; supplied artwork is rendered only within the hero region. */
final class BoxiTheme {
    static final int CYAN=0xFF00D9FF,BLUE=0xFF007BFF,SILVER=0xFFE1EAF3,MUTED=0xFF9AAEC6,BG=0xFF020713,RED=0xFFFF3E53,AMBER=0xFFFFC347;
    enum State { DISCONNECTED, CONNECTING, CONNECTED }
    static State state(String phase,boolean busy){
        if("READY".equals(phase)||"RUNNING".equals(phase))return State.CONNECTED;
        if(busy||"CONNECTING".equals(phase)||"VERIFYING".equals(phase)||"STOPPING".equals(phase))return State.CONNECTING;
        return State.DISCONNECTED;
    }
    static final class Glow extends Drawable {
        private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);private final boolean primary;private final float d;private boolean focus,pressed;
        Glow(Context c,boolean primary){this.primary=primary;d=c.getResources().getDisplayMetrics().density;}
        @Override public boolean isStateful(){return true;}
        @Override protected boolean onStateChange(int[] states){focus=pressed=false;for(int s:states){if(s==android.R.attr.state_focused)focus=true;if(s==android.R.attr.state_pressed)pressed=true;}invalidateSelf();return true;}
        @Override public void draw(Canvas c){
            RectF r=new RectF(getBounds());r.inset(5*d,5*d);float radius=(primary?38:18)*d;
            p.setStyle(Paint.Style.STROKE);p.setShader(null);
            for(int i=4;i>0;i--){p.setColor(Color.argb(10+i*3,0,174,255));p.setStrokeWidth((i*3+2)*d);c.drawRoundRect(r,radius,radius,p);}
            p.setStyle(Paint.Style.FILL);p.setColor(Color.WHITE);
            p.setShader(new LinearGradient(0,r.top,0,r.bottom,primary?new int[]{0xFF15E4FF,pressed?0xFF0046A6:0xFF008AFF,0xFF003DC0}:new int[]{0xFF102D49,0xFF061326,0xFF020A17},null,Shader.TileMode.CLAMP));
            c.drawRoundRect(r,radius,radius,p);p.setShader(null);p.setStyle(Paint.Style.STROKE);p.setColor(focus?Color.WHITE:primary?0xFF90F6FF:0xFF267DA8);p.setStrokeWidth((focus?3:1.4f)*d);c.drawRoundRect(r,radius,radius,p);
            if(primary){RectF top=new RectF(r);top.inset(3*d,3*d);p.setColor(0xFF00B5FF);p.setStrokeWidth(d);c.drawRoundRect(top,radius,radius,p);}
        }
        public void setAlpha(int a){} public void setColorFilter(ColorFilter f){} public int getOpacity(){return PixelFormat.TRANSLUCENT;}
    }
    static final class Backdrop extends Drawable {
        private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        @Override public void draw(Canvas c){
            Rect b=getBounds();float w=b.width(),h=b.height();c.drawColor(BG);
            p.setShader(new RadialGradient(w*.5f,h*.32f,w*.75f,new int[]{0xFF09224A,0xFF020713},null,Shader.TileMode.CLAMP));c.drawRect(b,p);p.setShader(null);
            Path left=new Path();left.moveTo(0,0);left.lineTo(w*.20f,0);left.lineTo(w*.09f,h*.08f);left.lineTo(0,h*.13f);left.close();p.setColor(0xFF072448);c.drawPath(left,p);
            Path edge=new Path();edge.moveTo(w*.20f,0);edge.lineTo(w*.09f,h*.08f);edge.lineTo(0,h*.13f);p.setStyle(Paint.Style.STROKE);p.setColor(CYAN);p.setStrokeWidth(2);c.drawPath(edge,p);
            Path lower=new Path();lower.moveTo(0,h*.88f);lower.lineTo(w*.06f,h*.98f);lower.lineTo(w*.94f,h*.98f);lower.lineTo(w,h*.88f);p.setColor(0xFF007EBF);p.setStrokeWidth(3);c.drawPath(lower,p);p.setStyle(Paint.Style.FILL);
        }
        public void setAlpha(int a){} public void setColorFilter(ColorFilter f){} public int getOpacity(){return PixelFormat.OPAQUE;}
    }
    static final class Icon extends Drawable {
        private final String type;private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);private int color;
        Icon(String type,int color){this.type=type;this.color=color;}
        @Override public void draw(Canvas canvas){
            Rect b=getBounds();canvas.save();canvas.translate(b.left,b.top);canvas.scale(b.width()/48f,b.height()/48f);p.setColor(color);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(3.5f);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);
            if(type.equals("power")){canvas.drawArc(new RectF(8,8,40,40),-55,290,false,p);canvas.drawLine(24,3,24,22,p);}
            else if(type.equals("globe")){canvas.drawCircle(24,24,18,p);canvas.drawOval(new RectF(15,6,33,42),p);canvas.drawLine(6,24,42,24,p);canvas.drawArc(new RectF(8,9,40,29),0,180,false,p);}
            else if(type.equals("clock")){canvas.drawCircle(24,27,16,p);canvas.drawLine(24,27,24,17,p);canvas.drawLine(24,27,32,31,p);canvas.drawLine(19,4,29,4,p);canvas.drawLine(24,4,24,10,p);canvas.drawLine(35,10,39,7,p);}
            else if(type.equals("apps")){for(int y=0;y<2;y++)for(int x=0;x<2;x++)canvas.drawRoundRect(new RectF(6+x*22,6+y*22,20+x*22,20+y*22),3,3,p);}
            else if(type.equals("gear")){canvas.drawCircle(24,24,12,p);canvas.drawCircle(24,24,4,p);for(int i=0;i<8;i++){double a=i*Math.PI/4;canvas.drawLine(24+(float)Math.cos(a)*13,24+(float)Math.sin(a)*13,24+(float)Math.cos(a)*19,24+(float)Math.sin(a)*19,p);}}
            else if(type.equals("wifi")){for(int i=0;i<3;i++)canvas.drawArc(new RectF(3+i*7,5+i*10,45-i*7,45),215,110,false,p);p.setStyle(Paint.Style.FILL);canvas.drawCircle(24,38,3,p);}
            canvas.restore();
        }
        public void setAlpha(int a){p.setAlpha(a);}public void setColorFilter(ColorFilter f){p.setColorFilter(f);}public int getOpacity(){return PixelFormat.TRANSLUCENT;}
    }
    static final class Brand extends View {
        private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);private final Icon wifi=new Icon("wifi",CYAN);
        Brand(Context c){super(c);setContentDescription("BoxiLink VPN, by Smart Box Connect");}
        @Override protected void onDraw(Canvas c){
            float w=getWidth(),h=getHeight(),d=getResources().getDisplayMetrics().density;
            int icon=(int)(30*d);wifi.setBounds((int)(w/2-icon/2),0,(int)(w/2+icon/2),icon);wifi.draw(c);
            String left="BOXILINK",right=" VPN";p.setTypeface(Typeface.create("sans-serif-condensed",Typeface.BOLD_ITALIC));p.setTextSize(34*d);
            float width=p.measureText(left+right);if(width>w*.96f)p.setTextSize(p.getTextSize()*w*.96f/width);
            float x=(w-p.measureText(left+right))/2,y=59*d;p.setColor(SILVER);c.drawText(left,x,y,p);x+=p.measureText(left);p.setColor(CYAN);c.drawText(right,x,y,p);
            p.setTypeface(Typeface.create("sans-serif",Typeface.ITALIC));p.setTextSize(13*d);p.setColor(SILVER);p.setTextAlign(Paint.Align.CENTER);c.drawText("by Smart Box Connect",w/2,79*d,p);p.setTextAlign(Paint.Align.LEFT);
        }
    }
    static final class Hero extends View {
        private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);private Bitmap normal,robot;private State state=State.DISCONNECTED;
        Hero(Context c){super(c);setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);}
        private Bitmap load(boolean connected){
            try(InputStream in=getContext().getAssets().open("boxilink/"+(connected?"connected.png":"disconnected.png"))){
                BitmapFactory.Options options=new BitmapFactory.Options();options.inSampleSize=2;
                return BitmapFactory.decodeStream(in,null,options);
            }catch(Exception e){return null;}
        }
        void setState(State s){if(state!=s){state=s;invalidate();}}
        @Override protected void onDraw(Canvas c){
            boolean connected=state==State.CONNECTED;
            if(connected&&robot==null)robot=load(true);if(!connected&&normal==null)normal=load(false);Bitmap b=connected?robot:normal;
            if(b==null)return;float w=getWidth(),h=getHeight();float cropW=b.getWidth()*.70f,cropH=b.getHeight()*.307f;float ratio=Math.min(w/cropW,h/cropH);float bw=cropW*ratio,bh=cropH*ratio;
            RectF target=new RectF((w-bw)/2,(h-bh)/2,(w+bw)/2,(h+bh)/2);p.setAlpha(state==State.CONNECTING?205:255);Rect source=new Rect((int)(b.getWidth()*.14f),(int)(b.getHeight()*.117f),(int)(b.getWidth()*.84f),(int)(b.getHeight()*.424f));c.drawBitmap(b,source,target,p);p.setAlpha(255);
            // Fade artwork edges into the native background without baking controls into a picture.
            float edge=Math.min(w*.06f,18*getResources().getDisplayMetrics().density);
            p.setShader(new LinearGradient(0,0,edge,0,new int[]{BG,0x00020713},null,Shader.TileMode.CLAMP));c.drawRect(0,0,edge,h,p);
            p.setShader(new LinearGradient(w-edge,0,w,0,new int[]{0x00020713,BG},null,Shader.TileMode.CLAMP));c.drawRect(w-edge,0,w,h,p);
            p.setShader(new LinearGradient(0,0,0,edge,new int[]{BG,0x00020713},null,Shader.TileMode.CLAMP));c.drawRect(0,0,w,edge,p);
            p.setShader(new LinearGradient(0,h-22*getResources().getDisplayMetrics().density,0,h,new int[]{0x00020713,BG},null,Shader.TileMode.CLAMP));c.drawRect(0,h*.8f,w,h,p);p.setShader(null);
        }
    }
}
