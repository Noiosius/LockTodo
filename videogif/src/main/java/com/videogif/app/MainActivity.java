package com.videogif.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.*;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.view.*;
import android.widget.*;
import androidx.media3.common.*;
import androidx.media3.common.audio.AudioProcessor;
import androidx.media3.common.audio.SonicAudioProcessor;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.effect.*;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.transformer.*;
import androidx.media3.ui.PlayerView;
import java.io.*;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@UnstableApi
public class MainActivity extends Activity {
    private static final int PICK=41;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private LinearLayout root, body, tools, gifOptions, controls;
    private PlayerView preview;
    private FrameLayout stage;
    private View.OnTouchListener previewTouch;
    private TextView modeHelp;
    private String previewEffectKey="";
    private boolean rawPreview=false;
    private TextView empty, info, time, play, status, save, trimLabel, muteButton;
    private SeekBar timeline, startBar, endBar;
    private Spinner ratio, mode, resolution, speed, fps, colors, direction, repeat, background, format;
    private Uri source, pendingSharedVideo;
    private ExoPlayer player;
    private int srcW,srcH,rotation,customX=5,customY=7;
    private long duration,from,to;
    private boolean mute,busy,updating,dragging;
    private volatile boolean dead;
    private int mp4Res=0,gifRes=0,lastFormat=1;
    private volatile boolean cancel;
    private float zoom=1f,panX=0f,panY=0f,lastX,lastY;
    private int customColor=Color.BLACK;
    private Transformer transformer;
    private File tempVideo;
    private ProgressBar progress;
    private LinearLayout progressRow;
    private TextView cancelButton;
    private String exportPhase="";
    private final String[] ratios={"원본","1:1","4:3","3:4","16:9","9:16","사용자 지정"};
    private final String[] speeds={"0.25×","0.5×","0.75×","1×","1.25×","1.5×","2×","3×","4×"};
    private final float[] speedValues={.25f,.5f,.75f,1f,1.25f,1.5f,2f,3f,4f};
    private final int[] fpsValues={5,10,15,20,24,30};
    private final int[] resValues={0,1080,720,480,360,240};
    private final int[] colorValues={32,64,128,256};
    private final Runnable tick=new Runnable(){
        @Override public void run(){
            if(dead)return;
            if(player!=null && source!=null && !dragging){
                long pos=player.getCurrentPosition();
                if(pos>=to && to>from && (player.getPlayWhenReady() || player.getPlaybackState()==Player.STATE_ENDED)){player.pause();player.seekTo(from);pos=from;}
                timeline.setProgress(scale(pos)); time.setText(clock(pos)+" / "+clock(duration));
                play.setText(player.getPlayWhenReady()?"Ⅱ":"▶");
            }
            if(busy && transformer!=null && !cancel){
                ProgressHolder holder=new ProgressHolder();
                if(transformer.getProgress(holder)==Transformer.PROGRESS_STATE_AVAILABLE) setExportProgress(holder.progress);
            }
            main.postDelayed(this,150);
        }
    };
    private int dp(float n){return Math.round(n*getResources().getDisplayMetrics().density);}
    @Override public void onCreate(Bundle saved){
        super.onCreate(saved);
        getWindow().setStatusBarColor(Color.BLACK);getWindow().setNavigationBarColor(Color.BLACK);
        buildUi();
        main.post(tick);
        handleSharedVideo(getIntent());
    }
    @Override protected void onNewIntent(Intent intent){
        super.onNewIntent(intent);
        setIntent(intent);
        handleSharedVideo(intent);
    }
    @SuppressWarnings("deprecation")
    private void handleSharedVideo(Intent intent){
        if(intent==null||!Intent.ACTION_SEND.equals(intent.getAction()))return;
        Uri uri=null;
        Object stream=intent.getParcelableExtra(Intent.EXTRA_STREAM);
        if(stream instanceof Uri)uri=(Uri)stream;
        if(uri==null&&intent.getClipData()!=null&&intent.getClipData().getItemCount()>0)uri=intent.getClipData().getItemAt(0).getUri();
        if(uri==null)uri=intent.getData();
        if(uri==null||!"content".equals(uri.getScheme())){message("공유된 영상을 열 수 없습니다");return;}
        String type=intent.getType();
        if(type!=null&&!type.startsWith("video/")){message("영상 파일만 편집할 수 있습니다");return;}
        if(busy){pendingSharedVideo=uri;message("현재 저장이 끝나면 공유 영상을 엽니다");return;}
        load(uri);
    }
    private TextView label(String value,int sp){
        TextView t=new TextView(this);t.setText(value);t.setTextColor(0xffeeeeee);t.setTextSize(sp);t.setGravity(Gravity.CENTER_VERTICAL);return t;
    }
    private TextView button(String value,Runnable action){
        TextView t=label(value,15);t.setGravity(Gravity.CENTER);t.setPadding(dp(10),dp(7),dp(10),dp(7));
        GradientDrawable g=new GradientDrawable();g.setColor(0xff222222);g.setCornerRadius(dp(8));t.setBackground(g);
        t.setOnClickListener(v->{if(!busy)action.run();});return t;
    }
    private LinearLayout row(){
        LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.HORIZONTAL);l.setGravity(Gravity.CENTER_VERTICAL);return l;
    }
    private void addEqual(LinearLayout row,View v){
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,dp(44),1);p.setMargins(dp(3),dp(3),dp(3),dp(3));row.addView(v,p);
    }
    private void section(String s){TextView t=label(s,12);t.setTextColor(0xff888888);t.setPadding(dp(4),dp(9),0,dp(2));tools.addView(t);}
    private Spinner choice(LinearLayout parent,String caption,String[] values,int selected,Runnable callback){
        LinearLayout r=row();
        TextView t=label(caption,14);r.addView(t,new LinearLayout.LayoutParams(0,dp(42),1));
        Spinner s=new Spinner(this,Spinner.MODE_DROPDOWN);
        ArrayAdapter<String> a=new ArrayAdapter<String>(this,android.R.layout.simple_spinner_item,values){
            @Override public View getView(int p,View v,android.view.ViewGroup group){TextView text=(TextView)super.getView(p,v,group);text.setTextColor(Color.WHITE);return text;}
            @Override public View getDropDownView(int p,View v,android.view.ViewGroup group){TextView text=(TextView)super.getDropDownView(p,v,group);text.setTextColor(Color.WHITE);text.setBackgroundColor(0xff222222);text.setPadding(dp(12),dp(12),dp(12),dp(12));return text;}
        };
        a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);s.setAdapter(a);s.setSelection(selected);
        r.addView(s,new LinearLayout.LayoutParams(dp(155),dp(42)));parent.addView(r);
        s.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
            public void onItemSelected(AdapterView<?> a,View v,int pos,long id){if(!updating && callback!=null)callback.run();}
            public void onNothingSelected(AdapterView<?> a){}
        });
        return s;
    }
    private SeekBar slider(int max,int val){
        SeekBar s=new SeekBar(this);s.setMax(max);s.setProgress(val);s.setProgressTintList(ColorStateList.valueOf(0xffbbbbbb));s.setThumbTintList(ColorStateList.valueOf(Color.WHITE));return s;
    }
    private void buildUi(){
        updating=true;
        root=new LinearLayout(this);root.setOrientation(1);root.setBackgroundColor(Color.BLACK);root.setPadding(dp(12),dp(7),dp(12),dp(8));
        setContentView(root);
        LinearLayout top=row();TextView pick=button("＋",this::pick);top.addView(pick,new LinearLayout.LayoutParams(dp(48),dp(44)));
        TextView title=label("Video & GIF",16);title.setGravity(Gravity.CENTER);top.addView(title,new LinearLayout.LayoutParams(0,dp(44),1));
        save=button("저장",this::export);top.addView(save,new LinearLayout.LayoutParams(dp(64),dp(44)));root.addView(top);
        stage=new FrameLayout(this);stage.setBackgroundColor(0xff080808);
        preview=(PlayerView)getLayoutInflater().inflate(R.layout.preview,stage,false);stage.addView(preview,new FrameLayout.LayoutParams(-1,-1));
        empty=label("＋  영상 선택",16);empty.setGravity(Gravity.CENTER);stage.addView(empty,new FrameLayout.LayoutParams(-1,-1));empty.setOnClickListener(v->pick());
        int screenH=getResources().getDisplayMetrics().heightPixels;
        root.addView(stage,new LinearLayout.LayoutParams(-1,Math.max(dp(170),Math.min(dp(330),screenH*38/100))));
        ScaleGestureDetector detector=new ScaleGestureDetector(this,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
            @Override public boolean onScale(ScaleGestureDetector d){
                if(source==null||busy||mode.getSelectedItemPosition()!=0)return false;
                zoom=Math.max(1,Math.min(4,zoom*d.getScaleFactor()));return true;
            }
        });
        previewTouch=(v,e)->{
            if(source==null||busy||mode.getSelectedItemPosition()!=0)return false;
            detector.onTouchEvent(e);
            switch(e.getActionMasked()){
                case MotionEvent.ACTION_DOWN:lastX=e.getX();lastY=e.getY();return true;
                case MotionEvent.ACTION_MOVE:
                    if(!detector.isInProgress()&&e.getPointerCount()==1){
                        panX=clamp(panX+(e.getX()-lastX)/Math.max(1,v.getWidth())*2,-1,1);
                        panY=clamp(panY+(e.getY()-lastY)/Math.max(1,v.getHeight())*2,-1,1);
                    }
                    lastX=e.getX();lastY=e.getY();return true;
                case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:applyPreview();return true;
                default:return true;
            }
        };
        preview.setOnTouchListener(previewTouch);
        info=label("영상을 선택하세요",12);info.setTextColor(0xffaaaaaa);info.setGravity(Gravity.CENTER);root.addView(info);
        LinearLayout playback=row();play=button("▶",()->{
            if(player==null)return;
            if(player.getPlayWhenReady())player.pause();else{
                if(player.getPlaybackState()==Player.STATE_IDLE)player.prepare();
                if(player.getCurrentPosition()<from||player.getCurrentPosition()>=to||player.getPlaybackState()==Player.STATE_ENDED)player.seekTo(from);
                player.play();
            }
        });playback.addView(play,new LinearLayout.LayoutParams(dp(44),dp(40)));
        timeline=slider(1000,0);playback.addView(timeline,new LinearLayout.LayoutParams(0,dp(40),1));root.addView(playback);
        time=label("00:00 / 00:00",12);time.setGravity(Gravity.CENTER);root.addView(time);
        timeline.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar s,int p,boolean user){if(user&&player!=null){long ms=duration*p/1000;player.seekTo(ms);time.setText(clock(ms)+" / "+clock(duration));}}
            public void onStartTrackingTouch(SeekBar s){dragging=true;}
            public void onStopTrackingTouch(SeekBar s){dragging=false;}
        });
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(false);
        tools=new LinearLayout(this);tools.setOrientation(1);scroll.addView(tools);
        root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        section("화면");
        ratio=choice(tools,"비율",ratios,0,()->{zoom=1;panX=panY=0;applyPreview();});
        LinearLayout customRow=row();addEqual(customRow,button("사용자 지정 비율",this::customRatio));addEqual(customRow,button("↻ 90°",()->{rotation=(rotation+90)%360;zoom=1;panX=panY=0;applyPreview();}));tools.addView(customRow);
        mode=choice(tools,"비율 변경 방식",new String[]{"자르기","맞추기 (여백)","늘리기"},0,()->{updateModeHelp();applyPreview();});
        modeHelp=label("",12);modeHelp.setTextColor(0xffaaaaaa);modeHelp.setPadding(dp(4),dp(3),dp(4),dp(7));tools.addView(modeHelp);updateModeHelp();
        LinearLayout resetRow=row();addEqual(resetRow,button("자르기 위치 초기화",()->{zoom=1;panX=panY=0;applyPreview();}));tools.addView(resetRow);
        section("구간");
        trimLabel=label("00:00 – 00:00",13);tools.addView(trimLabel);
        startBar=slider(1000,0);endBar=slider(1000,1000);tools.addView(startBar);tools.addView(endBar);
        SeekBar.OnSeekBarChangeListener trimming=new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar bar,int p,boolean user){if(!user||duration==0)return;
                if(bar==startBar){from=Math.min(duration*p/1000,Math.max(0,to-100));startBar.setProgress(scale(from));}
                else{to=Math.max(duration*p/1000,Math.min(duration,from+100));endBar.setProgress(scale(to));}
                trimLabel.setText(clock(from)+" – "+clock(to));if(player!=null){player.pause();player.seekTo(bar==startBar?from:Math.max(from,to-1));}refreshInfo();
            }
            public void onStartTrackingTouch(SeekBar b){dragging=true;}
            public void onStopTrackingTouch(SeekBar b){dragging=false;}
        };
        startBar.setOnSeekBarChangeListener(trimming);endBar.setOnSeekBarChangeListener(trimming);
        LinearLayout trimRow=row();addEqual(trimRow,button("시작·끝 직접 입력",this::trimDialog));addEqual(trimRow,button("전체 구간",()->{from=0;to=duration;updateTrim();}));tools.addView(trimRow);
        section("출력");
        format=choice(tools,"형식",new String[]{"MP4","GIF"},1,()->{
            if(gifOptions==null||resolution==null)return;
            int selected=format.getSelectedItemPosition();
            if(selected!=lastFormat){
                if(lastFormat==0)mp4Res=resolution.getSelectedItemPosition();else gifRes=resolution.getSelectedItemPosition();
                lastFormat=selected;resolution.setSelection(selected==0?mp4Res:gifRes);
            }
            gifOptions.setVisibility(isGif()?View.VISIBLE:View.GONE);applyPreview();
        });
        resolution=choice(tools,"긴 변 해상도",new String[]{"원본","1080 px","720 px","480 px","360 px","240 px","직접 입력"},0,this::applyPreview);
        speed=choice(tools,"재생 속도",speeds,3,()->{if(player!=null)player.setPlaybackSpeed(rate());refreshInfo();});
        muteButton=button("음소거 OFF",()->{mute=!mute;muteButton.setText(mute?"음소거 ON":"음소거 OFF");if(player!=null)player.setVolume(mute?0:1);});tools.addView(muteButton,new LinearLayout.LayoutParams(-1,dp(44)));
        gifOptions=new LinearLayout(this);gifOptions.setOrientation(1);tools.addView(gifOptions);
        fps=choice(gifOptions,"GIF FPS",new String[]{"5","10","15","20","24","30"},5,this::refreshInfo);
        colors=choice(gifOptions,"색상 수",new String[]{"32","64","128","256 (최고 화질)"},3,this::refreshInfo);
        direction=choice(gifOptions,"재생 방향",new String[]{"정방향","역방향","왕복"},0,this::refreshInfo);
        repeat=choice(gifOptions,"반복",new String[]{"무한","1회","2회","3회","5회","10회"},0,null);
        background=choice(gifOptions,"여백 색상",new String[]{"검정","흰색","사용자 지정"},0,null);
        gifOptions.addView(button("사용자 지정 여백 색상",this::colorDialog));
        gifOptions.setVisibility(isGif()?View.VISIBLE:View.GONE);
        status=label("",12);status.setTextColor(0xffaaaaaa);root.addView(status);
        progressRow=row();
        progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);progress.setProgressTintList(ColorStateList.valueOf(0xffdddddd));
        progressRow.addView(progress,new LinearLayout.LayoutParams(0,dp(12),1));
        cancelButton=button("취소",this::cancelExport);
        cancelButton.setOnClickListener(v->{if(busy&&!cancel)cancelExport();});
        LinearLayout.LayoutParams cancelParams=new LinearLayout.LayoutParams(dp(60),dp(34));
        cancelParams.setMargins(dp(8),0,0,0);progressRow.addView(cancelButton,cancelParams);
        root.addView(progressRow,new LinearLayout.LayoutParams(-1,dp(38)));
        progressRow.setVisibility(View.GONE);
        updating=false;
    }
    private void pick(){
        if(busy)return;
        if(player!=null)player.pause();
        Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT);intent.setType("video/*");intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(intent,PICK);
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request!=PICK||result!=RESULT_OK||data==null||data.getData()==null)return;
        Uri uri=data.getData();
        try{
            getContentResolver().takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION);
        }catch(Exception ignored){}
        load(uri);
    }
    private void load(Uri uri){
        try(MediaMetadataRetriever mm=new MediaMetadataRetriever()){
            mm.setDataSource(this,uri);
            int w=Integer.parseInt(mm.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH));
            int h=Integer.parseInt(mm.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT));
            String rot=mm.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);
            int r=rot==null?0:Integer.parseInt(rot);
            long len=Long.parseLong(mm.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
            if(w<1||h<1||len<1)throw new IOException("영상 정보 없음");
            releasePreview();
            source=uri;srcW=r%180!=0?h:w;srcH=r%180!=0?w:h;duration=len;from=0;to=len;rotation=0;zoom=1;panX=panY=0;dragging=false;
            updating=true;ratio.setSelection(0,false);mode.setSelection(0,false);updating=false;
            timeline.setProgress(0);time.setText(clock(0)+" / "+clock(duration));play.setText("▶");status.setText("");empty.setVisibility(View.GONE);
            updateModeHelp();updateTrim();startPreview(0,false,false);
        }catch(Exception ex){message("영상을 열 수 없습니다: "+ex.getMessage());}
    }
    private void updateTrim(){
        startBar.setProgress(scale(from));endBar.setProgress(scale(to));trimLabel.setText(clock(from)+" – "+clock(to));refreshInfo();
    }
    private int scale(long value){return duration<=0?0:(int)Math.max(0,Math.min(1000,1000*value/duration));}
    private String clock(long ms){return String.format(Locale.US,"%02d:%02d.%01d",ms/60000,(ms/1000)%60,(ms/100)%10);}
    private float clamp(float x,float lo,float hi){return Math.max(lo,Math.min(hi,x));}
    private boolean isGif(){return format!=null&&format.getSelectedItemPosition()==1;}
    private float rate(){return speed==null?1:speedValues[speed.getSelectedItemPosition()];}
    private int rotatedW(){return rotation%180==0?srcW:srcH;}
    private int rotatedH(){return rotation%180==0?srcH:srcW;}
    private float aspect(){
        if(ratio==null||srcW==0)return 1;
        switch(ratio.getSelectedItemPosition()){
            case 1:return 1;case 2:return 4f/3;case 3:return 3f/4;case 4:return 16f/9;case 5:return 9f/16;case 6:return (float)customX/customY;
            default:return (float)rotatedW()/rotatedH();
        }
    }
    private int customRes=640;
    private int[] dimensions(boolean gif){
        float ar=aspect();
        int idx=resolution==null?0:resolution.getSelectedItemPosition();
        int edge=idx==6?customRes:resValues[idx];
        if(edge==0)edge=Math.max(rotatedW(),rotatedH());
        edge=Math.min(edge,4096);
        int w,h;if(ar>=1){w=edge;h=Math.round(edge/ar);}else{h=edge;w=Math.round(edge*ar);}
        return new int[]{Math.max(2,w/2*2),Math.max(2,h/2*2)};
    }
    private int layout(){int m=mode.getSelectedItemPosition();return m==0?Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP:m==1?Presentation.LAYOUT_SCALE_TO_FIT:Presentation.LAYOUT_STRETCH_TO_FIT;}
    private java.util.List<Effect> geometry(int w,int h){
        java.util.List<Effect> list=new ArrayList<>();
        if(rotation!=0)list.add(new ScaleAndRotateTransformation.Builder().setRotationDegrees(-rotation).build());
        if(mode.getSelectedItemPosition()==0){
            float sourceAspect=(float)rotatedW()/rotatedH(), target=(float)w/h;
            float halfX=Math.min(1,target/sourceAspect)/zoom,halfY=Math.min(1,sourceAspect/target)/zoom;
            float cx=-panX*(1-halfX),cy=panY*(1-halfY);
            list.add(new Crop(cx-halfX,cx+halfX,cy-halfY,cy+halfY));
        }
        list.add(Presentation.createForWidthAndHeight(w,h,layout()));
        return list;
    }
    private void updateModeHelp(){
        if(modeHelp==null||mode==null)return;
        String text;
        if(mode.getSelectedItemPosition()==0)text="화면을 가득 채웁니다. 비율은 유지하고 넘치는 부분은 잘라냅니다. 영상 위에서 드래그·두 손가락 확대 가능.";
        else if(mode.getSelectedItemPosition()==1)text="영상 전체를 비율 그대로 표시합니다. 남는 부분은 여백으로 채웁니다.";
        else text="영상 전체를 목표 비율에 맞게 가로·세로로 늘립니다. 잘리거나 여백이 없지만 모양이 변할 수 있습니다.";
        if(ratio!=null&&ratio.getSelectedItemPosition()==0)text+=" 먼저 원본 외의 비율을 선택하세요.";
        modeHelp.setText(text);
    }
    private void releasePreview(){
        ExoPlayer old=player;player=null;previewEffectKey="";
        if(old!=null){old.pause();preview.setPlayer(null);old.clearVideoSurface();old.stop();old.clearMediaItems();old.release();}
    }
    private void replacePreviewSurface(){
        if(preview!=null)stage.removeView(preview);
        preview=(PlayerView)getLayoutInflater().inflate(R.layout.preview,stage,false);
        stage.addView(preview,0,new FrameLayout.LayoutParams(-1,-1));
        preview.setOnTouchListener(previewTouch);
    }
    private boolean needsPreviewEffects(){
        return rotation!=0||ratio.getSelectedItemPosition()!=0||
            (mode.getSelectedItemPosition()==0&&(zoom>1.0001f||Math.abs(panX)>0.0001f||Math.abs(panY)>0.0001f));
    }
    private int[] previewDimensions(){
        int[] d=dimensions(isGif());int edge=Math.max(d[0],d[1]);float f=Math.min(1f,720f/edge);
        return new int[]{Math.max(2,(int)(d[0]*f)/2*2),Math.max(2,(int)(d[1]*f)/2*2)};
    }
    private String effectKey(){
        if(!needsPreviewEffects())return "original";
        int[] d=previewDimensions();
        return rotation+":"+mode.getSelectedItemPosition()+":"+d[0]+":"+d[1]+":"+zoom+":"+panX+":"+panY;
    }
    private void startPreview(long position,boolean autoPlay,boolean raw){
        releasePreview();replacePreviewSurface();rawPreview=raw;
        final ExoPlayer next=new ExoPlayer.Builder(this).build();player=next;
        next.addListener(new Player.Listener(){
            @Override public void onPlayerError(PlaybackException e){
                if(player!=next||dead||busy)return;
                if(!rawPreview&&needsPreviewEffects()){
                    long pos=next.getCurrentPosition();boolean playing=next.getPlayWhenReady();
                    main.post(()->{if(player==next&&!dead&&!busy){
                        startPreview(pos,playing,true);status.setText("원본 미리보기 모드 · 저장 효과는 유지됩니다");
                    }});
                }else{status.setText("재생 실패: "+e.getErrorCodeName());play.setText("▶");}
            }
            @Override public void onIsPlayingChanged(boolean playing){
                if(player==next)play.setText(next.getPlayWhenReady()?"Ⅱ":"▶");
            }
        });
        if(!raw){
            if(needsPreviewEffects()){int[] d=previewDimensions();next.setVideoEffects(geometry(d[0],d[1]));}
            previewEffectKey=effectKey();
        }
        next.setMediaItem(MediaItem.fromUri(source),Math.max(0,position));
        next.setVolume(mute?0:1);next.setPlaybackSpeed(rate());next.setPlayWhenReady(autoPlay);
        preview.setPlayer(next);next.prepare();
    }
    private void applyPreview(){
        updateModeHelp();
        if(player==null||source==null||ratio==null||mode==null||resolution==null)return;
        try{
            String key=effectKey();
            if(!key.equals(previewEffectKey)&&!rawPreview){
                long pos=player.getCurrentPosition();boolean playing=player.getPlayWhenReady();
                startPreview(pos,playing,false);
            }
        }catch(Exception ex){status.setText("미리보기 효과 제한: "+ex.getMessage());}
        refreshInfo();
    }
    private void refreshInfo(){
        if(source==null||resolution==null||ratio==null||format==null||speed==null)return;
        int[] d=dimensions(isGif());
        String text=d[0]+" × "+d[1]+"  ·  "+clock(Math.round((to-from)/rate()));
        if(isGif()&&fps!=null&&direction!=null){int n=frameCount();text+="  ·  "+n+" frames";}
        info.setText(text);
    }
    private int frameCount(){
        long n=Math.max(1L,(long)Math.ceil((to-from)/1000d/rate()*fpsValues[fps.getSelectedItemPosition()]));
        long total=direction.getSelectedItemPosition()==2?Math.max(1L,2*n-2):n;
        return (int)Math.min(Integer.MAX_VALUE,total);
    }
    private void customRatio(){
        LinearLayout box=new LinearLayout(this);box.setOrientation(1);box.setPadding(dp(20),0,dp(20),0);
        EditText a=number("가로",customX),b=number("세로",customY);box.addView(a);box.addView(b);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("사용자 지정 비율").setView(box).setNegativeButton("취소",null).setPositiveButton("적용",null).create();
        dialog.setOnShowListener(d->dialog.getButton(-1).setOnClickListener(v->{try{
            int x=Integer.parseInt(a.getText().toString()),y=Integer.parseInt(b.getText().toString());
            if(x<1||y<1||x>10000||y>10000||(float)x/y>16||(float)y/x>16)throw new Exception();
            customX=x;customY=y;ratio.setSelection(6);zoom=1;panX=panY=0;applyPreview();dialog.dismiss();
        }catch(Exception ex){a.setError("1:16 ~ 16:1 범위");}}));dialog.show();
    }
    private EditText number(String hint,long val){EditText e=new EditText(this);e.setHint(hint);e.setInputType(2);e.setText(""+val);return e;}
    private void trimDialog(){
        if(source==null)return;
        LinearLayout box=new LinearLayout(this);box.setOrientation(1);box.setPadding(dp(20),0,dp(20),0);
        EditText a=new EditText(this),b=new EditText(this);a.setInputType(8194);b.setInputType(8194);
        a.setHint("시작 (초)");b.setHint("끝 (초)");a.setText(""+from/1000d);b.setText(""+to/1000d);box.addView(a);box.addView(b);
        AlertDialog d=new AlertDialog.Builder(this).setTitle("구간 (초)").setView(box).setPositiveButton("적용",null).setNegativeButton("취소",null).create();
        d.setOnShowListener(x->d.getButton(-1).setOnClickListener(v->{try{
            long f=Math.round(Double.parseDouble(a.getText().toString())*1000),t=Math.round(Double.parseDouble(b.getText().toString())*1000);
            if(f<0||t>duration||t<=f)throw new Exception();from=f;to=t;updateTrim();if(player!=null){player.pause();player.seekTo(from);}d.dismiss();
        }catch(Exception ex){a.setError("유효한 영상 구간을 입력하세요");}}));d.show();
    }
    private void colorDialog(){
        EditText e=new EditText(this);e.setSingleLine(true);e.setText(String.format(Locale.US,"#%06X",customColor&0xffffff));
        AlertDialog d=new AlertDialog.Builder(this).setTitle("여백 색상 (#RRGGBB)").setView(e).setPositiveButton("적용",null).setNegativeButton("취소",null).create();
        d.setOnShowListener(x->d.getButton(-1).setOnClickListener(v->{try{
            String s=e.getText().toString().trim();if(!s.matches("#[0-9a-fA-F]{6}"))throw new Exception();
            customColor=Color.parseColor(s);background.setSelection(2);d.dismiss();
        }catch(Exception ex){e.setError("#RRGGBB 형식");}}));d.show();
    }
    private void resolutionDialog(Runnable next){
        EditText e=number("긴 변(px)",customRes);
        AlertDialog d=new AlertDialog.Builder(this).setTitle("해상도 (긴 변)").setView(e).setPositiveButton("적용",null).setNegativeButton("취소",null).create();
        d.setOnShowListener(x->d.getButton(-1).setOnClickListener(v->{try{
            int a=Integer.parseInt(e.getText().toString());if(a<16||a>4096)throw new Exception();customRes=a;d.dismiss();refreshInfo();if(next!=null)next.run();
        }catch(Exception ex){e.setError("16~4096 px");}}));d.show();
    }
    private void export(){
        if(source==null){pick();return;}
        if(resolution.getSelectedItemPosition()==6){resolutionDialog(this::beginExport);return;}
        beginExport();
    }
    private void setEditEnabled(View view,boolean enabled){
        if(view instanceof Spinner||view instanceof SeekBar||view.isClickable())view.setEnabled(enabled);
        if(view instanceof ViewGroup && !(view instanceof Spinner)){ViewGroup group=(ViewGroup)view;for(int i=0;i<group.getChildCount();i++)setEditEnabled(group.getChildAt(i),enabled);}
    }
    private void setExportProgress(int value){
        if(!busy||cancel)return;
        int percent=Math.max(0,Math.min(100,value));
        progress.setIndeterminate(false);progress.setProgress(percent);status.setText(exportPhase+" "+percent+"%");
    }
    private void setExportPhase(String phase,boolean indeterminate){
        exportPhase=phase;progress.setIndeterminate(indeterminate);progress.setProgress(0);status.setText(phase+(indeterminate?"":" 0%"));
    }
    private void beginExport(){
        final boolean gif=isGif();
        final int[] size=dimensions(gif);
        final int targetFps=fpsValues[fps.getSelectedItemPosition()],palette=colorValues[colors.getSelectedItemPosition()],dir=direction.getSelectedItemPosition();
        final int[] loops={0,1,2,3,5,10};
        final int count=loops[repeat.getSelectedItemPosition()];
        final int bg=background.getSelectedItemPosition()==0?Color.BLACK:background.getSelectedItemPosition()==1?Color.WHITE:customColor;
        final float ar=(float)rotatedW()/rotatedH();
        final boolean fit=mode.getSelectedItemPosition()==1;
        if(gif&&frameCount()>1800){message("GIF는 최대 1800 프레임입니다. 구간 또는 FPS를 줄이세요.");return;}
        if(gif&&frameCount()*(long)size[0]*size[1]>900000000L){message("GIF 크기가 너무 큽니다. 해상도나 구간을 줄이세요.");return;}
        if(to<=from){message("영상 구간을 확인하세요.");return;}
        releasePreview();
        busy=true;cancel=false;getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setEditEnabled(tools,false);timeline.setEnabled(false);save.setEnabled(false);play.setEnabled(false);
        cancelButton.setEnabled(true);progressRow.setVisibility(View.VISIBLE);
        setExportPhase(gif?"영상 처리 중":"영상 변환 중",true);
        try{
            tempVideo=File.createTempFile("video_edit_",".mp4",getCacheDir());if(!tempVideo.delete())throw new IOException("임시 파일 초기화 실패");
            MediaItem item=new MediaItem.Builder().setUri(source).setClippingConfiguration(new MediaItem.ClippingConfiguration.Builder().setStartPositionMs(from).setEndPositionMs(to).build()).build();
            java.util.List<Effect> video=geometry(size[0],size[1]);
            java.util.List<AudioProcessor> audio=new ArrayList<>();
            if(rate()!=1f){video.add(new SpeedChangeEffect(rate()));if(!mute&&!gif){SonicAudioProcessor sonic=new SonicAudioProcessor();sonic.setSpeed(rate());audio.add(sonic);}}
            EditedMediaItem edited=new EditedMediaItem.Builder(item).setRemoveAudio(mute||gif).setEffects(new Effects(audio,video)).build();
            transformer=new Transformer.Builder(this).setVideoMimeType(MimeTypes.VIDEO_H264).setAudioMimeType(MimeTypes.AUDIO_AAC)
                .addListener(new Transformer.Listener(){
                    @Override public void onCompleted(Composition composition,ExportResult result){
                        transformer=null;if(cancel||dead){cleanup();return;}
                        File input=tempVideo;setExportPhase(gif?"GIF 인코딩 중":"갤러리에 저장 중",!gif);
                        worker.execute(()->{
                            File output=input;
                            try{
                                if(gif){output=File.createTempFile("animated_",".gif",getCacheDir());writeGif(input,output,targetFps,palette,dir,count,bg,fit,ar);}
                                if(cancel||dead)throw new IOException("취소됨");
                                main.post(()->{if(busy&&!cancel&&!dead)setExportPhase("갤러리에 저장 중",true);});
                                saveToGallery(output,gif);
                                main.post(()->finishExport("저장 완료"));
                            }catch(Exception ex){main.post(()->finishExport(cancel?"취소됨":"저장 실패: "+ex.getMessage()));}
                            finally{if(!output.equals(input))output.delete();input.delete();}
                        });
                    }
                    @Override public void onError(Composition composition,ExportResult result,ExportException ex){transformer=null;finishExport("변환 실패: "+ex.getMessage());}
                }).build();
            transformer.start(edited,tempVideo.getAbsolutePath());
        }catch(Exception ex){finishExport("변환 실패: "+ex.getMessage());}
    }
    private void writeGif(File input,File output,int fps,int palette,int dir,int repeat,int bg,boolean fit,float sourceAr)throws Exception{
        try(MediaMetadataRetriever mm=new MediaMetadataRetriever()){
            mm.setDataSource(input.getAbsolutePath());
            long length=Long.parseLong(mm.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
            int w=Integer.parseInt(mm.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH));
            int h=Integer.parseInt(mm.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT));
            String r=mm.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);
            if(r!=null&&Integer.parseInt(r)%180!=0){int old=w;w=h;h=old;}
            if(w<2||h<2||w>4096||h>4096)throw new IOException("GIF 크기 오류");
            int n=Math.max(1,(int)Math.ceil(length*fps/1000d)),total=dir==2?Math.max(1,2*n-2):n;
            if(total>1800)throw new IOException("GIF 프레임 제한");
            int[] pixels=new int[w*h];
            Bitmap frame=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);Canvas canvas=new Canvas(frame);Paint paint=new Paint(Paint.FILTER_BITMAP_FLAG);
            try(GifWriter out=new GifWriter(new BufferedOutputStream(new FileOutputStream(output)),w,h,palette,repeat)){
                for(int i=0;i<total;i++){
                    if(cancel||dead)throw new IOException("취소됨");
                    int idx=dir==1?n-1-i:dir==2&&i>=n?2*n-2-i:i;
                    long time=Math.min(Math.max(0,length*1000-1),Math.round(idx*1000000d/fps));
                    Bitmap bmp=mm.getScaledFrameAtTime(time,MediaMetadataRetriever.OPTION_CLOSEST,w,h);
                    if(bmp==null)throw new IOException("프레임 읽기 실패");
                    canvas.drawColor(Color.BLACK);canvas.drawBitmap(bmp,null,new Rect(0,0,w,h),paint);bmp.recycle();
                    if(fit&&bg!=Color.BLACK){
                        Paint fill=new Paint();fill.setColor(bg);float target=(float)w/h;
                        if(target>sourceAr){float bar=(w-h*sourceAr)/2;canvas.drawRect(0,0,Math.max(0,bar),h,fill);canvas.drawRect(w-bar,0,w,h,fill);}
                        else{float bar=(h-w/sourceAr)/2;canvas.drawRect(0,0,w,Math.max(0,bar),fill);canvas.drawRect(0,h-bar,w,h,fill);}
                    }
                    frame.getPixels(pixels,0,w,0,0,w,h);
                    int delay=(int)(Math.round((i+1)*100d/fps)-Math.round(i*100d/fps));out.frame(pixels,delay);
                    if(i%5==0||i==total-1){final int p=(i+1)*100/total;main.post(()->{if(busy&&!dead&&transformer==null)setExportProgress(p);});}
                }
            }finally{frame.recycle();}
        }
    }
    private void saveToGallery(File file,boolean gif)throws Exception{
        String name="VideoGIF_"+System.currentTimeMillis()+(gif?".gif":".mp4");
        ContentValues v=new ContentValues();v.put(MediaStore.MediaColumns.DISPLAY_NAME,name);
        v.put(MediaStore.MediaColumns.MIME_TYPE,gif?"image/gif":"video/mp4");v.put(MediaStore.MediaColumns.RELATIVE_PATH,(gif?Environment.DIRECTORY_PICTURES:Environment.DIRECTORY_MOVIES)+"/Video & GIF");v.put(MediaStore.MediaColumns.IS_PENDING,1);
        Uri collection=gif?MediaStore.Images.Media.EXTERNAL_CONTENT_URI:MediaStore.Video.Media.EXTERNAL_CONTENT_URI;
        Uri dest=getContentResolver().insert(collection,v);if(dest==null)throw new IOException("저장 위치 생성 실패");
        try{
            try(InputStream in=new FileInputStream(file);OutputStream out=getContentResolver().openOutputStream(dest)){
                if(out==null)throw new IOException("파일 열기 실패");byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1){if(cancel||dead)throw new IOException("취소됨");out.write(b,0,n);}
            }
            if(cancel||dead)throw new IOException("취소됨");
            v.clear();v.put(MediaStore.MediaColumns.IS_PENDING,0);getContentResolver().update(dest,v,null,null);
        }catch(Exception ex){getContentResolver().delete(dest,null,null);throw ex;}
    }
    private void cancelExport(){if(!busy||cancel)return;cancel=true;cancelButton.setEnabled(false);status.setText("취소 중");progress.setIndeterminate(true);if(transformer!=null){transformer.cancel();transformer=null;finishExport("취소됨");}}
    private void cleanup(){if(tempVideo!=null){tempVideo.delete();tempVideo=null;}}
    private void finishExport(String msg){
        cleanup();busy=false;if(dead)return;getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        progress.setIndeterminate(false);progressRow.setVisibility(View.GONE);setEditEnabled(tools,true);timeline.setEnabled(true);save.setEnabled(true);play.setEnabled(true);
        status.setText(msg);
        if(pendingSharedVideo!=null){Uri next=pendingSharedVideo;pendingSharedVideo=null;load(next);}
        if(source!=null&&player==null)startPreview(from,false,false);
    }
    private void message(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
    @Override protected void onPause(){super.onPause();if(player!=null)player.pause();}
    @Override protected void onDestroy(){dead=true;cancel=true;main.removeCallbacks(tick);if(transformer!=null){transformer.cancel();transformer=null;cleanup();}releasePreview();worker.shutdownNow();super.onDestroy();}
}
