package app.wensarafet.tracker;
import android.app.Activity;
import android.os.Bundle;
import android.widget.FrameLayout;
import android.view.WindowManager;
/** Isolated UI-only host compiled into debug builds; absent from the owner release. */
public final class WenMotionTestHostActivity extends Activity {
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        setShowWhenLocked(true);setTurnScreenOn(true);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setContentView(new FrameLayout(this));
    }
}
