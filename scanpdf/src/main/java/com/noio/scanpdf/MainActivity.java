package com.noio.scanpdf;

import android.app.Activity;
import android.content.*;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.BitmapFactory;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.view.*;
import android.widget.*;
import com.google.mlkit.vision.documentscanner.*;
import java.io.*;
import java.util.*;
import java.text.SimpleDateFormat;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private static final int SCAN=101;
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ArrayList<File> pages=new ArrayList<>();
    private final ArrayList<Uri> lastSaved=new ArrayList<>();
    private File pdf,session;
    private int page=0;
    private boolean busy=false,opening=false;
    private volatile boolean destroyed=false;
    private String lastType="application/pdf";
    private TextView status,indicator;
    private Button scanButton,pdfButton,jpgButton,shareButton,prev,next;
    private ImageView preview;
    private Bitmap shown;

    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private TextView text(String value,int size){
        TextView t=new TextView(this);t.setText(value);t.setTextSize(size);t.setTextColor(Color.WHITE);t.setGravity(Gravity.CENTER);return t;
    }
    private Button button(String title,Runnable action){
        Button b=new Button(this);b.setText(title);b.setAllCaps(false);b.setTextColor(Color.WHITE);b.setTextSize(15);
        GradientDrawable bg=new GradientDrawable();bg.setColor(0xff292929);bg.setCornerRadius(dp(8));b.setBackground(bg);
        b.setOnClickListener(v->action.run());return b;
    }
    private LinearLayout row(){
        LinearLayout r=new LinearLayout(this);r.setOrientation(LinearLayout.HORIZONTAL);r.setGravity(Gravity.CENTER);return r;
    }
    private void equal(LinearLayout row,View v,int height){
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,dp(height),1);
        p.setMargins(dp(4),dp(4),dp(4),dp(4));row.addView(v,p);
    }
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        getWindow().setStatusBarColor(Color.BLACK);getWindow().setNavigationBarColor(Color.BLACK);
        LinearLayout root=new LinearLayout(this);root.setOrientation(1);root.setPadding(dp(12),dp(8),dp(12),dp(8));root.setBackgroundColor(Color.BLACK);
        setContentView(root);
        TextView title=text("Scan & PDF",18);root.addView(title,new LinearLayout.LayoutParams(-1,dp(44)));
        scanButton=button("문서 스캔 / 사진 선택",this::openScanner);root.addView(scanButton,new LinearLayout.LayoutParams(-1,dp(54)));
        preview=new ImageView(this);preview.setScaleType(ImageView.ScaleType.FIT_CENTER);preview.setBackgroundColor(0xff101010);
        root.addView(preview,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout nav=row();prev=button("‹",()->move(-1));next=button("›",()->move(1));indicator=text("문서를 스캔하세요",14);
        nav.addView(prev,new LinearLayout.LayoutParams(dp(56),dp(42)));
        nav.addView(indicator,new LinearLayout.LayoutParams(0,dp(42),1));
        nav.addView(next,new LinearLayout.LayoutParams(dp(56),dp(42)));root.addView(nav);
        LinearLayout actions=row();pdfButton=button("PDF 저장",()->save(true));jpgButton=button("JPG 저장",()->save(false));equal(actions,pdfButton,48);equal(actions,jpgButton,48);root.addView(actions);
        shareButton=button("저장한 파일 공유",this::share);root.addView(shareButton,new LinearLayout.LayoutParams(-1,dp(44)));
        status=text("",12);status.setTextColor(0xffaaaaaa);root.addView(status,new LinearLayout.LayoutParams(-1,dp(34)));
        if(state!=null){
            String dir=state.getString("session");if(dir!=null){
                File f=new File(dir);if(f.getParentFile()!=null&&f.getParentFile().equals(getCacheDir())&&f.isDirectory()){
                    session=f;File[] list=f.listFiles((d,n)->n.endsWith(".jpg"));if(list!=null){Arrays.sort(list);pages.addAll(Arrays.asList(list));}
                    File p=new File(f,"scan.pdf");if(p.isFile())pdf=p;page=Math.max(0,Math.min(state.getInt("page"),pages.size()-1));
                }
            }
        }
        refresh();
        if(state==null)main.post(this::openScanner);
    }
    @Override protected void onSaveInstanceState(Bundle state){
        super.onSaveInstanceState(state);if(session!=null)state.putString("session",session.getAbsolutePath());state.putInt("page",page);
    }
    private void openScanner(){
        if(busy||opening||destroyed)return;
        opening=true;status.setText("스캔 준비 중");refreshButtons();
        GmsDocumentScannerOptions options=new GmsDocumentScannerOptions.Builder()
            .setGalleryImportAllowed(true).setPageLimit(50)
            .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG,GmsDocumentScannerOptions.RESULT_FORMAT_PDF)
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL).build();
        GmsDocumentScanning.getClient(options).getStartScanIntent(this)
            .addOnSuccessListener(sender->{
                if(destroyed)return;
                try{startIntentSenderForResult(sender,SCAN,null,0,0,0);}
                catch(Exception e){opening=false;status.setText("스캔 실행 실패: "+e.getMessage());refreshButtons();}
            })
            .addOnFailureListener(e->{if(destroyed)return;opening=false;status.setText("스캔 준비 실패 · Google Play 서비스 및 인터넷 확인");refreshButtons();});
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request!=SCAN)return;
        opening=false;
        if(result!=RESULT_OK||data==null){status.setText("");refreshButtons();return;}
        GmsDocumentScanningResult scan=GmsDocumentScanningResult.fromActivityResultIntent(data);
        if(scan==null||scan.getPages()==null||scan.getPages().isEmpty()||scan.getPdf()==null){
            status.setText("스캔 결과가 없습니다");refreshButtons();return;
        }
        ArrayList<Uri> uris=new ArrayList<>();for(GmsDocumentScanningResult.Page p:scan.getPages())uris.add(p.getImageUri());
        Uri pdfUri=scan.getPdf().getUri();
        busy=true;status.setText("스캔 결과 불러오는 중");refreshButtons();
        io.execute(()->{
            File dir=new File(getCacheDir(),"scan_"+UUID.randomUUID());
            ArrayList<File> output=new ArrayList<>();
            try{
                if(!dir.mkdir())throw new IOException("임시 폴더 생성 실패");
                for(int i=0;i<uris.size();i++){File f=new File(dir,String.format(Locale.US,"%04d.jpg",i+1));copyFromUri(uris.get(i),f);output.add(f);}
                File outPdf=new File(dir,"scan.pdf");copyFromUri(pdfUri,outPdf);
                main.post(()->{
                    if(destroyed){deleteSession(dir);return;}
                    File old=session;session=dir;pages.clear();pages.addAll(output);pdf=outPdf;page=0;lastSaved.clear();busy=false;
                    status.setText("스캔 완료 · "+pages.size()+"장");refresh();if(old!=null&&!old.equals(dir))deleteSession(old);
                });
            }catch(Exception e){deleteSession(dir);main.post(()->{if(!destroyed){busy=false;status.setText("불러오기 실패: "+e.getMessage());refreshButtons();}});}
        });
    }
    private void copyFromUri(Uri uri,File file)throws IOException{
        try(InputStream in=getContentResolver().openInputStream(uri);OutputStream out=new FileOutputStream(file)){
            if(in==null)throw new IOException("파일 열기 실패");copy(in,out);
        }
    }
    private static void copy(InputStream in,OutputStream out)throws IOException{
        byte[] buf=new byte[65536];int n;while((n=in.read(buf))!=-1)out.write(buf,0,n);
    }
    private static void deleteSession(File dir){
        File[] fs=dir.listFiles();if(fs!=null)for(File f:fs)f.delete();dir.delete();
    }
    private void move(int delta){
        if(busy||pages.isEmpty())return;page=Math.max(0,Math.min(pages.size()-1,page+delta));refresh();
    }
    private void refresh(){
        preview.setImageDrawable(null);if(shown!=null){shown.recycle();shown=null;}
        if(pages.isEmpty())indicator.setText("문서를 스캔하세요");
        else{
            indicator.setText((page+1)+" / "+pages.size());
            File f=pages.get(page);BitmapFactory.Options opts=new BitmapFactory.Options();opts.inJustDecodeBounds=true;
            BitmapFactory.decodeFile(f.getAbsolutePath(),opts);int max=Math.max(opts.outWidth,opts.outHeight);opts.inJustDecodeBounds=false;opts.inSampleSize=1;
            while(max/opts.inSampleSize>1800)opts.inSampleSize*=2;
            shown=BitmapFactory.decodeFile(f.getAbsolutePath(),opts);preview.setImageBitmap(shown);
        }
        refreshButtons();
    }
    private void enabled(Button b,boolean active){b.setEnabled(active);b.setAlpha(active?1f:.35f);}
    private void refreshButtons(){
        boolean ready=!busy&&!opening;
        enabled(scanButton,ready);enabled(pdfButton,ready&&pdf!=null);enabled(jpgButton,ready&&!pages.isEmpty());
        enabled(prev,ready&&page>0);enabled(next,ready&&page+1<pages.size());enabled(shareButton,ready&&!lastSaved.isEmpty());
    }
    private void save(boolean asPdf){
        if(busy||opening||pdf==null||pages.isEmpty())return;
        busy=true;status.setText("저장 중");refreshButtons();
        final ArrayList<File> inputs=new ArrayList<>();if(asPdf)inputs.add(pdf);else inputs.addAll(pages);
        String prefix="Scan_"+new SimpleDateFormat("yyyyMMdd_HHmmss_SSS",Locale.US).format(new Date());
        io.execute(()->{
            ArrayList<Uri> saved=new ArrayList<>();
            try{
                for(int i=0;i<inputs.size();i++){
                    String name=prefix+(asPdf?".pdf":String.format(Locale.US,"_%03d.jpg",i+1));
                    saved.add(publish(inputs.get(i),name,asPdf));
                }
                main.post(()->{if(destroyed)return;lastSaved.clear();lastSaved.addAll(saved);lastType=asPdf?"application/pdf":"image/jpeg";busy=false;status.setText(asPdf?"PDF 저장 완료 · 다운로드/Scan & PDF":"JPG 저장 완료 · 사진/Scan & PDF");refreshButtons();});
            }catch(Exception e){for(Uri uri:saved)try{getContentResolver().delete(uri,null,null);}catch(Exception ignored){}main.post(()->{if(!destroyed){busy=false;status.setText("저장 실패: "+e.getMessage());refreshButtons();}});}
        });
    }
    private Uri publish(File file,String name,boolean asPdf)throws IOException{
        ContentValues values=new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME,name);values.put(MediaStore.MediaColumns.MIME_TYPE,asPdf?"application/pdf":"image/jpeg");
        values.put(MediaStore.MediaColumns.RELATIVE_PATH,(asPdf?Environment.DIRECTORY_DOWNLOADS:Environment.DIRECTORY_PICTURES)+"/Scan & PDF");
        values.put(MediaStore.MediaColumns.IS_PENDING,1);
        Uri collection=asPdf?MediaStore.Downloads.EXTERNAL_CONTENT_URI:MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
        Uri uri=getContentResolver().insert(collection,values);if(uri==null)throw new IOException("저장 위치 생성 실패");
        try{
            try(InputStream in=new FileInputStream(file);OutputStream out=getContentResolver().openOutputStream(uri)){
                if(out==null)throw new IOException("파일 쓰기 실패");copy(in,out);
            }
            values.clear();values.put(MediaStore.MediaColumns.IS_PENDING,0);getContentResolver().update(uri,values,null,null);return uri;
        }catch(Exception e){getContentResolver().delete(uri,null,null);throw new IOException(e);}
    }
    private void share(){
        if(lastSaved.isEmpty()||busy)return;
        Intent i=new Intent(lastSaved.size()==1?Intent.ACTION_SEND:Intent.ACTION_SEND_MULTIPLE);i.setType(lastType);
        if(lastSaved.size()==1)i.putExtra(Intent.EXTRA_STREAM,lastSaved.get(0));else i.putParcelableArrayListExtra(Intent.EXTRA_STREAM,new ArrayList<>(lastSaved));
        ClipData clips=ClipData.newUri(getContentResolver(),"scan",lastSaved.get(0));for(int n=1;n<lastSaved.size();n++)clips.addItem(new ClipData.Item(lastSaved.get(n)));
        i.setClipData(clips);i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(i,"공유"));
    }
    @Override protected void onDestroy(){destroyed=true;main.removeCallbacksAndMessages(null);io.shutdown();preview.setImageDrawable(null);if(shown!=null)shown.recycle();super.onDestroy();}
}
