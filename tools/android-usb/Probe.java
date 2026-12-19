package usb;
import android.app.*;
import android.content.*;
import android.os.*;
import android.view.*;
import android.view.inspector.WindowInspector;
import android.widget.*;
import android.graphics.*;
import java.util.concurrent.*;
import java.util.*;
import com.myapp.myapplication.WordFlowApp;
import com.myapp.myapplication.core.session.AccountSession;
import com.myapp.myapplication.data.remote.dto.AuthDtos;

public class Probe extends Instrumentation {
    WordFlowApp app;
    Activity a;
    String mode, error="";
    String url="http://127.0.0.1:8002/", phrase="come up with";
    public void onCreate(Bundle args) {super.onCreate(args); mode=args.getString("mode","local");start();}
    void check(boolean ok,String reason){if(!ok) throw new AssertionError(reason);}
    void log(String s){Bundle b=new Bundle();b.putString("stream",s+"\n");sendStatus(1,b);}
    TextView v(String name){return a.findViewById(app.getResources().getIdentifier(name,"id",app.getPackageName()));}
    void press(String id){v(id).performClick();}
    void ui(Runnable r){
        FutureTask<Void> f=new FutureTask<>(r,null);
        runOnMainSync(f);
        try{f.get();}catch(Exception e){throw new RuntimeException(e);}
        waitForIdleSync();
    }
    String read(String id){String[] s={""};ui(()->s[0]=v(id).getText().toString());return s[0];}
    void until(String id,String part,int seconds){
        for(int i=0;i<seconds*4;i++){if(read(id).contains(part))return;SystemClock.sleep(250);}
        throw new AssertionError(id+"="+read(id)+" status="+read("status"));
    }
    void save(String name){
        SystemClock.sleep(400);
        ui(()->{
            View root=a.getWindow().getDecorView();
            Bitmap b=Bitmap.createBitmap(root.getWidth(),root.getHeight(),Bitmap.Config.ARGB_8888);
            root.draw(new Canvas(b));
            try(java.io.OutputStream out=app.openFileOutput("usb-"+name+".png",0)){
                b.compress(Bitmap.CompressFormat.PNG,100,out);
            }catch(Exception ex){throw new RuntimeException(ex);}finally{b.recycle();}
        });
    }
    void connect() throws Exception {
        if(AccountSession.isLoggedIn(app)){
            check(AccountSession.username(app).startsWith("wfusb") && url.equals(AccountSession.currentServer(app)),"unrelated session");
            return;
        }
        CountDownLatch saved=new CountDownLatch(1), auth=new CountDownLatch(1);
        app.getSettingsRepository().saveConnection(url,"",saved::countDown);
        check(saved.await(20,TimeUnit.SECONDS),"save");
        check(url.equals(AccountSession.currentServer(app)),"server mismatch");
        AccountSession.register(app,"wfusb"+Long.toHexString(System.currentTimeMillis()),UUID.randomUUID()+"X7",
            new AccountSession.ResultCallback<AuthDtos.AuthData>(){
                public void onSuccess(AuthDtos.AuthData data){auth.countDown();}
                public void onError(String s){error=s;auth.countDown();}
            });
        check(auth.await(25,TimeUnit.SECONDS)&&error.isEmpty(),"register "+error);
        log("registered and signed in");
    }
    void open(String term){
        Intent intent=new Intent().setClassName(app,app.getPackageName()+".ui.ai.MemoryActivity")
                .putExtra("target",term).putExtra("pack","KAOYAN_1").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        a=startActivitySync(intent);
        waitForIdleSync();
    }
    void generate(){
        ui(()->press("custom"));
        SystemClock.sleep(450);
        ui(()->{
            for(View root:WindowInspector.getGlobalWindowViews()){
                Button b=root.findViewById(android.R.id.button1);
                if(b!=null && "生成练习".contentEquals(b.getText())){b.performClick();return;}
            }
            throw new AssertionError("dialog");
        });
        until("phase","AI 生成",70);
        log(read("line"));save("online");
        ui(()->press("next"));
        String missing=read("line").toLowerCase(Locale.ROOT).contains("come up ______")?"with":phrase;
        ui(()->{v("answer").setText(missing);press("next");});
        check(read("feedback").contains("独立"),"recall");
        ui(()->press("next"));
        save("transfer");
        ui(()->{v("answer").setText(phrase);press("next");press("next");});
        check(read("title").contains("2 / 2"),"transfer");
        ui(()->press("keep"));
        until("keep","已收录",10);
        log(read("title")+" "+read("keep"));save("result");
    }
    public void onStart(){
        Bundle b=new Bundle();
        try {
            waitForIdleSync(); app=(WordFlowApp)getTargetContext().getApplicationContext();
            if("connect".equals(mode)||"generate".equals(mode)) connect();
            if(!"connect".equals(mode)){
                boolean local="local".equals(mode);
                open(local?"mitigate":phrase);
                if("generate".equals(mode))generate();
                else{
                    until("phase",local?"本地原创":"AI 生成",15);
                    check(read("phrase").contains(local?"mitigate":phrase),"phrase");
                    log(read("phase")+" "+read("line")); save(mode);
                }
            }
            b.putString("stream",mode+" PASS\n");finish(Activity.RESULT_OK,b);
        }catch(Throwable e){b.putString("stream",LogText(e));finish(Activity.RESULT_CANCELED,b);}
    }
    String LogText(Throwable e){return android.util.Log.getStackTraceString(e);}
}

