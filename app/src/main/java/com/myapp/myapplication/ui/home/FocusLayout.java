package com.myapp.myapplication.ui.home;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.*;
import android.util.AttributeSet;
import android.view.View;

import androidx.constraintlayout.widget.ConstraintLayout;
import androidx.core.graphics.ColorUtils;
import com.myapp.myapplication.R;
import com.myapp.myapplication.core.theme.ThemeManager;
import com.myapp.myapplication.core.ui.SceneView;

/** Safe-area measurements are independent of theme and background choice. */
public final class FocusLayout extends ConstraintLayout {
    public FocusLayout(Context c, AttributeSet attrs) { super(c,attrs); }
    private int dp(int value) { return ThemeManager.dp(getContext(),value); }

    @Override protected void onMeasure(int ws,int hs) {
        int w=MeasureSpec.getSize(ws)-getPaddingLeft()-getPaddingRight();
        int h=MeasureSpec.getSize(hs)-getPaddingTop()-getPaddingBottom();
        View tile=findViewById(R.id.focusCheck);
        LayoutParams p=(LayoutParams)tile.getLayoutParams();
        int side=Math.min(dp(156),Math.max(dp(108),Math.round(w*.373f)));
        side=Math.min(side,Math.max(dp(102),h-dp(204)));
        p.width=p.height=side;
        p.topMargin=0;
        int bottom=Math.max(dp(8),Math.min(dp(22),Math.round(h*.024f)));
        for(int id:new int[]{R.id.learn,R.id.review}){
            LayoutParams gate=(LayoutParams)findViewById(id).getLayoutParams();
            gate.bottomMargin=h<dp(360)?dp(6):bottom;
        }
        findViewById(R.id.questGate).setVisibility(h>=dp(390)?VISIBLE:GONE);
        View story=findViewById(R.id.storyCard);
        story.setVisibility(h>=dp(510) && w>=dp(290)?VISIBLE:GONE);
        super.onMeasure(ws,hs);
    }

    @Override protected void onLayout(boolean changed,int l,int t,int r,int b){
        super.onLayout(changed,l,t,r,b);
        View check=findViewById(R.id.focusCheck);
        int min=getPaddingTop()+(check.getLeft()>=dp(70)?dp(4):dp(62));
        View story=findViewById(R.id.storyCard);
        int max=(story.getVisibility()==VISIBLE?story:findViewById(R.id.learn)).getTop()-check.getHeight()-dp(10);
        if(findViewById(R.id.questGate).getVisibility()==VISIBLE)min=Math.max(min,dp(74));
        int target=Math.round(getHeight()*.302f)-check.getHeight()/2;
        int y=Math.max(min,Math.min(max,target));
        check.offsetTopAndBottom(y-check.getTop());
        if(changed) refreshGlass();
    }

    /** One low resolution sample per scene or layout change. No per-frame capture. */
    public void refreshGlass(){
        if(getWidth()==0||getParent()==null)return;
        SceneView scene=((View)getParent()).findViewById(R.id.scene);
        int step=Math.max(1,dp(12));
        Bitmap sample=Bitmap.createBitmap(Math.max(1,getWidth()/step),Math.max(1,getHeight()/step),Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(sample);
        canvas.scale((float)sample.getWidth()/getWidth(),(float)sample.getHeight()/getHeight());
        scene.draw(canvas);
        for(int id:new int[]{R.id.avatar,R.id.questGate,R.id.focusCheck,R.id.storyCard,R.id.learn,R.id.review}){
            View view=findViewById(id);
            boolean corner=id==R.id.avatar;
            float radius=dp(corner?24:id==R.id.focusCheck?32:10);
            var palette=ThemeManager.palette(getContext());
            int opacity=ThemeManager.preferences(getContext()).glassStrength();
            int alpha=(palette.type.dark?96:169)+opacity/2;
            int base=ColorUtils.setAlphaComponent(palette.surface,alpha);
            int top=ColorUtils.blendARGB(base,Color.WHITE,palette.type.dark?.06f:.24f);
            GradientDrawable surface=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{top,base});
            surface.setCornerRadius(radius);
            surface.setStroke(Math.max(1,dp(1)),0x1affffff);
            Drawable glass=surface;
            if(!corner && view.getWidth()>0 && view.getHeight()>0){
                var blur=new android.graphics.drawable.shapes.RoundRectShape(
                        new float[]{radius,radius,radius,radius,radius,radius,radius,radius},null,null);
                ShapeDrawable layer=new ShapeDrawable(blur);
                BitmapShader shader=new BitmapShader(sample,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP);
                Matrix m=new Matrix();
                m.setScale((float)getWidth()/sample.getWidth(),(float)getHeight()/sample.getHeight());
                m.postTranslate(-view.getLeft(),-view.getTop());
                shader.setLocalMatrix(m);
                layer.getPaint().setShader(shader);
                layer.getPaint().setFilterBitmap(true);
                layer.getPaint().setAlpha(palette.type.dark?180:100);
                glass=new LayerDrawable(new Drawable[]{layer,surface});
            }
            if(corner)glass=new InsetDrawable(glass,dp(3));
            view.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(
                    ColorUtils.setAlphaComponent(palette.accent,65)),glass,null));
        }
    }
}
