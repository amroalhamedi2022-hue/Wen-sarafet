package app.wensarafet.tracker;

import android.app.Activity;
import android.app.Dialog;
import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.os.PowerManager;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Shared-origin compact glass panel. Only the transient bridge deforms; the settled panel is clean. */
final class WenContextualDialog {
    private final Activity activity;
    private final View source;
    private final Dialog dialog;
    private final GlassRoot root;
    private final LinearLayout panel;
    private final ScrollView content;
    private final View footer;
    private final TextView title;
    private ValueAnimator animator;
    private float progress=0f,originX,originY,scaleX=.90f,scaleY=.90f;
    private final RectF anchor=new RectF();
    private boolean ready,closing,hasAnchor;
    private int targetX,targetY;
    WenContextualDialog(Activity activity,View source,ScrollView content){
        this(activity,source,"تفاصيل العملية",content,null);
    }
    WenContextualDialog(Activity activity,View source,String heading,ScrollView content,View footer){
        this.activity=activity;this.source=source;this.content=content;this.footer=footer;
        dialog=new Dialog(activity){
            @Override public void onBackPressed(){WenContextualDialog.this.close(null);}
        };
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setOnKeyListener((d,key,event)->{
            if(key!=android.view.KeyEvent.KEYCODE_BACK)return false;
            if(event.getAction()==android.view.KeyEvent.ACTION_UP&&!event.isCanceled())close(null);
            return true;
        });
        root=new GlassRoot(activity);
        panel=Ui.column(activity);
        panel.setBackground(Ui.glassListBackground(activity,24));
        panel.setClipToOutline(true);panel.setClickable(true);
        panel.setPadding(dp(12),dp(8),dp(12),dp(10));
        title=Ui.text(activity,heading,17,Ui.TEXT,true);
        title.setGravity(Gravity.CENTER);title.setMinHeight(dp(38));
        title.setPadding(0,dp(5),0,dp(5));
        panel.addView(title,new LinearLayout.LayoutParams(-1,-2));
        content.setFillViewport(false);
        content.setVerticalScrollBarEnabled(false);
        panel.addView(content,new LinearLayout.LayoutParams(-1,-2));
        if(footer!=null)panel.addView(footer,new LinearLayout.LayoutParams(-1,-2));
        panel.setAlpha(0f);
        root.addView(panel,new FrameLayout.LayoutParams(1,1,Gravity.TOP|Gravity.LEFT));
        root.setOnClickListener(v->close(null));
        dialog.setContentView(root);
        dialog.setOnCancelListener(d->stopAnimation());
        dialog.setOnDismissListener(d->stopAnimation());
    }
    private int dp(int value){return Ui.dp(activity,value);}
    private boolean motionEnabled(){
        PowerManager power=activity.getSystemService(PowerManager.class);
        return ValueAnimator.areAnimatorsEnabled()&&(power==null||!power.isPowerSaveMode());
    }
    void show(){
        dialog.show();
        Window w=dialog.getWindow();if(w==null)return;
        w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        w.setLayout(-1,-1);
        // Native cross-window background blur when hardware/system allows. A dim fallback
        // remains readable on unsupported GPUs or reduced-power settings.
        WindowManager wm=activity.getSystemService(WindowManager.class);
        try{
            if(wm!=null&&wm.isCrossWindowBlurEnabled()&&motionEnabled()){
                WindowManager.LayoutParams a=w.getAttributes();
                a.flags|=WindowManager.LayoutParams.FLAG_BLUR_BEHIND;
                a.setBlurBehindRadius(dp(15));w.setAttributes(a);
            }
        }catch(RuntimeException unsupported){/* Keep the dim fallback. */}
        WenTouchRipple.bindWindow(content);
        if(footer!=null)WenTouchRipple.bindWindow(footer);
        Runnable position=()->{
            if(!dialog.isShowing()||closing)return;
            int rw=root.getWidth(),rh=root.getHeight();
            if(rw<=0||rh<=0)return;
            int width=Math.max(1,Math.min(dp(390),rw-dp(28)));
            int maxHeight=Math.max(1,Math.min(dp(570),rh-dp(30)));
            int inner=Math.max(1,width-panel.getPaddingLeft()-panel.getPaddingRight());
            int exact=View.MeasureSpec.makeMeasureSpec(inner,View.MeasureSpec.EXACTLY);
            int free=View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED);
            title.measure(exact,free);
            if(footer!=null)footer.measure(exact,free);
            View child=content.getChildAt(0);
            if(child!=null)child.measure(exact,free);
            int chrome=panel.getPaddingTop()+panel.getPaddingBottom()+title.getMeasuredHeight()+(footer==null?0:footer.getMeasuredHeight());
            int scrollHeight=Math.max(1,Math.min(maxHeight-chrome,child==null?1:child.getMeasuredHeight()));
            content.setLayoutParams(new LinearLayout.LayoutParams(-1,scrollHeight));
            int height=Math.min(maxHeight,chrome+scrollHeight);
            int[] r=new int[2];root.getLocationOnScreen(r);
            if(source!=null&&source.isAttachedToWindow()&&source.getWidth()>0&&source.getHeight()>0){
                int[] a=new int[2];source.getLocationOnScreen(a);
                anchor.set(a[0]-r[0],a[1]-r[1],a[0]-r[0]+source.getWidth(),a[1]-r[1]+source.getHeight());
                hasAnchor=true;
            }
            float cx=hasAnchor?anchor.centerX():rw/2f,cy=hasAnchor?anchor.centerY():rh/2f;
            targetX=clamp(Math.round(cx-width/2f),dp(14),rw-width-dp(14));
            float top=cy-height/2f;
            // Upper controls open downward; lower controls open upward; middle controls expand both ways.
            if(hasAnchor&&cy<rh*.30f)top=anchor.bottom+dp(4);
            else if(hasAnchor&&cy>rh*.70f)top=anchor.top-height-dp(4);
            targetY=clamp(Math.round(top),dp(15),rh-height-dp(15));
            FrameLayout.LayoutParams p=new FrameLayout.LayoutParams(width,height,Gravity.TOP|Gravity.LEFT);
            p.leftMargin=targetX;p.topMargin=targetY;panel.setLayoutParams(p);
            if(hasAnchor){
                scaleX=Math.max(.12f,Math.min(1f,anchor.width()/width));
                scaleY=Math.max(.12f,Math.min(1f,anchor.height()/height));
                originX=cx-targetX-width/2f;originY=cy-targetY-height/2f;
            }
            ready=true;apply(0f);animate(1f,null);
        };
        if(root.getWidth()>0&&root.getHeight()>0)root.post(position);
        else root.getViewTreeObserver().addOnGlobalLayoutListener(new android.view.ViewTreeObserver.OnGlobalLayoutListener(){
            @Override public void onGlobalLayout(){
                if(root.getWidth()<=0||root.getHeight()<=0)return;
                root.getViewTreeObserver().removeOnGlobalLayoutListener(this);
                position.run();
            }
        });
        if(Build.VERSION.SDK_INT>=34)w.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,new Gesture());
        else if(Build.VERSION.SDK_INT>=33)w.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,()->close(null));
    }
    private static int clamp(int value,int min,int max){return Math.max(min,Math.min(Math.max(min,max),value));}
    private void apply(float value){
        progress=value;
        float v=Math.max(0f,Math.min(1f,value));
        panel.setScaleX(scaleX+(1f-scaleX)*value);panel.setScaleY(scaleY+(1f-scaleY)*value);
        panel.setTranslationX(originX*(1f-v));panel.setTranslationY(originY*(1f-v));
        panel.setAlpha(Math.min(1f,v*2.8f));
        root.setBackgroundColor(Color.argb((int)(80*v),0,0,0));root.invalidate();
    }
    private void stopAnimation(){
        if(animator!=null){animator.removeAllListeners();animator.cancel();animator=null;}
    }
    private void animate(float target,Runnable done){
        stopAnimation();
        if(!ready||!motionEnabled()){apply(target);if(done!=null)done.run();return;}
        animator=ValueAnimator.ofFloat(progress,target);
        animator.setDuration(Math.max(90,(long)(330*Math.abs(target-progress))));
        animator.setInterpolator(t->WenLiquidPhysics.spring(t,420f,.68f,.33f));
        animator.addUpdateListener(a->apply((float)a.getAnimatedValue()));
        if(done!=null)animator.addListener(new android.animation.AnimatorListenerAdapter(){@Override public void onAnimationEnd(android.animation.Animator a){done.run();}});
        animator.start();
    }
    void close(Runnable after){
        if(closing)return;closing=true;
        animate(0f,()->{dialog.dismiss();if(after!=null)after.run();});
    }
    /** A soft, short-lived liquid neck between the anchor and moving panel.
     * It is drawn behind the panel, and fades to ZERO before the final state.
     * No side lobes/duplicate element survive once the popup is open. */
    private final class GlassRoot extends FrameLayout {
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path bridge=new Path();
        GlassRoot(Activity host){super(host);setWillNotDraw(false);}
        @Override protected void onDraw(Canvas canvas){
            super.onDraw(canvas);
            float v=Math.max(0f,Math.min(1f,progress));
            if(!ready||!hasAnchor||v<=.015f||v>=.82f)return;
            float sx=anchor.centerX(),sy=anchor.centerY();
            float ex=targetX+panel.getWidth()/2f+panel.getTranslationX();
            float ey=targetY+panel.getHeight()/2f+panel.getTranslationY();
            float dx=ex-sx,dy=ey-sy,length=(float)Math.hypot(dx,dy);
            if(length<dp(3))return;
            float nx=-dy/length,ny=dx/length;
            float w=Math.min(dp(19),Math.min(anchor.width(),anchor.height())*.30f);
            float neck=w*(1f-.7f*v),cap=w*(.7f+.3f*v);
            float fade=(float)Math.sin(Math.PI*Math.min(1f,v/.82f));
            bridge.reset();bridge.moveTo(sx+nx*cap,sy+ny*cap);
            bridge.cubicTo(sx+dx*.36f+nx*neck,sy+dy*.36f+ny*neck,ex-dx*.36f+nx*neck,ey-dy*.36f+ny*neck,ex+nx*w,ey+ny*w);
            bridge.lineTo(ex-nx*w,ey-ny*w);
            bridge.cubicTo(ex-dx*.36f-nx*neck,ey-dy*.36f-ny*neck,sx+dx*.36f-nx*neck,sy+dy*.36f-ny*neck,sx-nx*cap,sy-ny*cap);bridge.close();
            paint.setStyle(Paint.Style.FILL);paint.setColor(Ui.SURFACE);paint.setAlpha((int)(130*fade));canvas.drawPath(bridge,paint);
            paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(1));paint.setColor(Color.WHITE);paint.setAlpha((int)(65*fade));canvas.drawPath(bridge,paint);
        }
    }
    @android.annotation.TargetApi(34)
    private final class Gesture implements android.window.OnBackAnimationCallback {
        @Override public void onBackStarted(android.window.BackEvent e){if(!closing)stopAnimation();}
        @Override public void onBackProgressed(android.window.BackEvent e){if(!closing&&ready&&motionEnabled())apply(1f-e.getProgress());}
        @Override public void onBackCancelled(){if(!closing)animate(1f,null);}
        @Override public void onBackInvoked(){close(null);}
    }
}
