package app.wensarafet.tracker;
/** Finite damped spring using the Kit's stiffness/damping, no permanent frame loop. */
final class WenLiquidPhysics {
    static final float BUTTON_STIFFNESS=420f,BUTTON_DAMPING=.56f,NAV_STIFFNESS=460f,NAV_DAMPING=.74f;
    static final float MAGNIFICATION=1.15f;
    private WenLiquidPhysics(){}
    static float spring(float fraction,float stiffness,float damping,float seconds){
        if(fraction<=0f)return 0f;if(fraction>=1f)return 1f;
        double w=Math.sqrt(stiffness), wd=w*Math.sqrt(1-damping*damping),t=fraction*seconds;
        double v=1-Math.exp(-damping*w*t)*(Math.cos(wd*t)+damping*w/wd*Math.sin(wd*t));
        return (float)Math.max(0,Math.min(1.04,v));
    }
}
