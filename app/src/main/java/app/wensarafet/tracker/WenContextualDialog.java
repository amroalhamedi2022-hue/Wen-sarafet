package app.wensarafet.tracker;

import android.app.Activity;
import android.app.Dialog;
import android.animation.ValueAnimator;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Button;

/** Lightweight shared-origin detail panel, with cancelable spring-like progress. */
final class WenContextualDialog {
    private final Activity activity;
    private final View source;
    private final Dialog dialog;
    private final FrameLayout root;
    private final LinearLayout panel;
    private ValueAnimator animator;
    private float progress=0f,originX,originY,scaleX=1f,scaleY=1f;
    private boolean ready,closing;
    WenContextualDialog(Activity activity,View source,ScrollView content){
        this.activity=activity;this.source=source;
        dialog=new Dialog(activity){
            @Override public void onBackPressed(){WenContextualDialog.this.close(null);}
        };
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        // Physical/software Back key fallback; API 33/34 gesture callbacks below
        // still own predictive gesture progress, cancel and commit.
        dialog.setOnKeyListener((d,key,event)->{
            if(key!=android.view.KeyEvent.KEYCODE_BACK)return false;
            if(event.getAction()==android.view.KeyEvent.ACTION_UP&&!event.isCanceled())close(null);
            return true;
        });
        root=new FrameLayout(activity);
        panel=Ui.column(activity);panel.setBackground(Ui.rounded(Ui.SURFACE,24,activity));
        panel.setClipToOutline(true);panel.setClickable(true);
        panel.setPadding(Ui.dp(activity,8),Ui.dp(activity,12),Ui.dp(activity,8),Ui.dp(activity,10));
        android.widget.TextView title=Ui.text(activity,"تفاصيل العملية",18,Ui.TEXT,true);
        title.setGravity(Gravity.CENTER);panel.addView(title,new LinearLayout.LayoutParams(-1,Ui.dp(activity,42)));
        panel.addView(content,new LinearLayout.LayoutParams(-1,0,1));
        Button close=new Button(activity);close.setText("إغلاق");close.setOnClickListener(v->close(null));panel.addView(close,new LinearLayout.LayoutParams(-1,Ui.dp(activity,48)));
        int width=Math.min(Ui.dp(activity,520),activity.getResources().getDisplayMetrics().widthPixels-Ui.dp(activity,32));
        int height=Math.min(Ui.dp(activity,560),activity.getResources().getDisplayMetrics().heightPixels-Ui.dp(activity,126));
        FrameLayout.LayoutParams p=new FrameLayout.LayoutParams(Math.max(1,width),Math.max(1,height),Gravity.CENTER);
        root.addView(panel,p);root.setOnClickListener(v->close(null));
        dialog.setContentView(root);dialog.setOnCancelListener(d->{if(animator!=null)animator.cancel();});
        dialog.setOnDismissListener(d->{if(animator!=null)animator.cancel();});
    }
    void show(){
        dialog.show();
        Window w=dialog.getWindow();if(w==null)return;
        w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        w.setLayout(-1,-1);
        panel.setAlpha(0f);for(int i=0;i<panel.getChildCount();i++)WenTouchRipple.bindWindow(panel.getChildAt(i));
        root.post(()->{
            if(!dialog.isShowing())return;
            int[] a=new int[2],b=new int[2];source.getLocationOnScreen(a);panel.getLocationOnScreen(b);
            if(source.isAttachedToWindow()&&source.getWidth()>0&&panel.getWidth()>0&&panel.getHeight()>0){
                scaleX=Math.min(1f,source.getWidth()/(float)panel.getWidth());scaleY=Math.min(1f,source.getHeight()/(float)panel.getHeight());
                originX=a[0]+source.getWidth()/2f-b[0]-panel.getWidth()/2f;originY=a[1]+source.getHeight()/2f-b[1]-panel.getHeight()/2f;
            }
            ready=true;apply(0f);animate(1f,null);
        });
        if(Build.VERSION.SDK_INT>=34)w.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,new Gesture());
        else if(Build.VERSION.SDK_INT>=33)w.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,()->close(null));
    }
    private void apply(float value){
        progress=value;panel.setScaleX(scaleX+(1f-scaleX)*value);panel.setScaleY(scaleY+(1f-scaleY)*value);
        panel.setTranslationX(originX*(1f-value));panel.setTranslationY(originY*(1f-value));
        panel.setAlpha(Math.min(1f,.25f+value));root.setBackgroundColor(Color.argb((int)(105*value),0,0,0));
    }
    private void animate(float target,Runnable done){
        if(animator!=null){animator.removeAllListeners();animator.cancel();}
        if(!ready||!ValueAnimator.areAnimatorsEnabled()){apply(target);if(done!=null)done.run();return;}
        animator=ValueAnimator.ofFloat(progress,target);animator.setDuration(Math.max(70,(long)(250*Math.abs(target-progress))));
        animator.setInterpolator(new android.view.animation.PathInterpolator(.2f,.8f,.2f,1f));
        animator.addUpdateListener(a->apply((float)a.getAnimatedValue()));
        if(done!=null)animator.addListener(new android.animation.AnimatorListenerAdapter(){@Override public void onAnimationEnd(android.animation.Animator a){done.run();}});
        animator.start();
    }
    void close(Runnable after){
        if(closing)return;closing=true;
        animate(0f,()->{dialog.dismiss();if(after!=null)after.run();});
    }
    @android.annotation.TargetApi(34)
    private final class Gesture implements android.window.OnBackAnimationCallback {
        @Override public void onBackStarted(android.window.BackEvent e){if(!closing&&animator!=null){animator.removeAllListeners();animator.cancel();}}
        @Override public void onBackProgressed(android.window.BackEvent e){if(!closing&&ready&&ValueAnimator.areAnimatorsEnabled())apply(1f-e.getProgress());}
        @Override public void onBackCancelled(){if(!closing)animate(1f,null);}
        @Override public void onBackInvoked(){close(null);}
    }
}
