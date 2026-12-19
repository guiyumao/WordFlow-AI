package usb;
import android.app.*;
import android.content.*;
import android.os.*;
import android.view.*;
import android.view.inspector.WindowInspector;
import android.widget.*;
import android.graphics.*;
import java.util.concurrent.*;
import com.myapp.myapplication.core.theme.*;
public class Probe extends Instrumentation {
    Activity a;
    Context app;
    String mode;
    public void onCreate(Bundle args){super.onCreate(args);mode=args.getString("mode","before");start();}
    View view(String id){return a.findViewById(app.getResources().getIdentifier(id,"id",app.getPackageName()));}
    void ui(Runnable r){
        FutureTask<Void> f=new FutureTask<>(r,null); runOnMainSync(f);
        try{f.get();}catch(Exception e){throw new RuntimeException(e);}
        waitForIdleSync();
    }
    void snap(String tag){
        SystemClock.sleep(750);
        ui(()->{
            View root=a.getWindow().getDecorView();
            for(View w:WindowInspector.getGlobalWindowViews())if(w.isShown()&&w.getWidth()>0&&w.getHeight()>root.getHeight()/2)root=w;
            Bitmap b=Bitmap.createBitmap(root.getWidth(),root.getHeight(),Bitmap.Config.ARGB_8888);
            root.draw(new Canvas(b));
            try(java.io.OutputStream out=app.openFileOutput("layout-"+tag+".png",0)){
                b.compress(Bitmap.CompressFormat.PNG,100,out);
            }catch(Exception ex){throw new RuntimeException(ex);}finally{b.recycle();}
        });
    }
    void home(){
        a=startActivitySync(new Intent().setClassName(app,app.getPackageName()+".MainActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK));
        SystemClock.sleep(850);
        ui(()->{for(View w:WindowInspector.getGlobalWindowViews()){
            Button later=w.findViewById(android.R.id.button2);
            if(later!=null&&"稍后设置".contentEquals(later.getText()))later.performClick();
        }});
    }
    void click(String name){ui(()->{View v=view(name); if(v==null||!v.isShown()||!v.performClick())throw new AssertionError(name);});}
    public void onStart(){
        Bundle b=new Bundle();
        try{
            waitForIdleSync(); app=getTargetContext().getApplicationContext();
            if(mode.equals("themes")){
                ThemePreferences prefs=new ThemePreferences(app);
                ThemeType old=prefs.theme(); boolean follow=prefs.followSystem();
                try{
                    prefs.setFollowSystem(false);
                    for(ThemeType type:ThemeType.values()){
                        prefs.setTheme(type);home();snap(type.id);ui(()->a.finish());SystemClock.sleep(300);
                    }
                }finally{prefs.setTheme(old);prefs.setFollowSystem(follow);SystemClock.sleep(500);}
            }else{
                home();
                if(mode.equals("before")||mode.equals("after")){
                    snap(mode+"-home");
                    for(String tab:new String[]{"vocabularyFragment","examFragment","aiLearningFragment","profileFragment"}){
                        click(tab);snap(mode+"-"+tab);
                    }
                }else if(mode.equals("check")){
                    snap("unchecked");click("focusCheck");SystemClock.sleep(900);snap("checked");click("focusCheck");snap("calendar");
                }else{
                    click(mode);snap(mode);
                }
            }
            b.putString("stream",mode+" PASS\n");finish(Activity.RESULT_OK,b);
        }catch(Throwable e){b.putString("stream",android.util.Log.getStackTraceString(e));finish(Activity.RESULT_CANCELED,b);}
    }
}
