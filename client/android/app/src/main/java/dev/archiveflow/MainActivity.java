package dev.archiveflow;

import android.app.*;
import android.content.*;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import androidx.media3.common.*;
import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.media3.session.MediaController;
import androidx.media3.session.SessionToken;
import androidx.media3.ui.PlayerView;
import com.google.common.util.concurrent.ListenableFuture;
import java.util.*;
import java.util.concurrent.*;
import okhttp3.*;
import org.json.*;

@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
public class MainActivity extends Activity {
    private static final int BG = Color.rgb(14,22,28), PANEL = Color.rgb(25,37,45), INK = Color.rgb(235,242,245), MUTED = Color.rgb(157,175,184), ACCENT = Color.rgb(184,243,107);
    private final ExecutorService io = Executors.newFixedThreadPool(4);
    private Server server;
    private MediaController controller;
    private ListenableFuture<MediaController> future;
    private LinearLayout rows;
    private TextView heading, status, playing;
    private PlayerView video;
    private Button toggle;
    private Button sortButton;
    private static final String[] SORT_FIELDS = {"published", "downloaded", "views", "likes", "duration"};
    private static final String[] SORT_LABELS = {"Date published", "Date downloaded", "Views", "Likes", "Duration"};
    private int sortChoice;
    private String section = "Videos", filter = "", filterTitle = "";
    private int page = 1, generation = 0;
    private boolean busy = false;
    private final ArrayList<JSONObject> videos = new ArrayList<>();
    private final ArrayList<MediaItem> pending = new ArrayList<>();
    private int pendingIndex;
    private final Player.Listener listener = new Player.Listener() {
        @Override public void onEvents(@NonNull Player p, @NonNull Player.Events events) { updatePlayer(); }
        @Override public void onPlayerError(@NonNull PlaybackException error) { toast("Playback failed: " + error.getErrorCodeName() + ". Check media access and codec support."); }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state); server = new Server(this);
        sortChoice = getPreferences(MODE_PRIVATE).getInt("video_sort", 0);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(BG));
        WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView()).setAppearanceLightStatusBars(false);
        WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView()).setAppearanceLightNavigationBars(false);
        buildUi(); connect();
        if (server.base().isEmpty() || server.token().isEmpty()) settings(); else reload();
    }
    private int dp(int x) { return Math.round(x * getResources().getDisplayMetrics().density); }
    private LinearLayout column() { LinearLayout v = new LinearLayout(this); v.setOrientation(LinearLayout.VERTICAL); return v; }
    private LinearLayout horizontal() { LinearLayout v = new LinearLayout(this); v.setOrientation(LinearLayout.HORIZONTAL); v.setGravity(Gravity.CENTER_VERTICAL); return v; }
    private TextView label(String text, int size, int color) {
        TextView v = new TextView(this); v.setText(text); v.setTextSize(size); v.setTextColor(color); v.setPadding(dp(8),dp(6),dp(8),dp(6)); return v;
    }
    private Button button(String text, Runnable action) {
        Button b = new Button(this); b.setText(text); b.setTextSize(12); b.setTextColor(ACCENT); b.setAllCaps(false);
        b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(PANEL)); b.setOnClickListener(v -> action.run()); return b;
    }
    private void buildUi() {
        LinearLayout root = column(); root.setBackgroundColor(BG); root.setPadding(dp(12),0,dp(12),0);
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            v.setPadding(dp(12) + bars.left, bars.top, dp(12) + bars.right, bars.bottom);
            return insets;
        });
        LinearLayout brand = horizontal();
        TextView name = label("▶  ArchiveFlow",24,INK); name.setTypeface(null,Typeface.BOLD);
        brand.addView(name,new LinearLayout.LayoutParams(0,dp(64),1)); brand.addView(button("Settings",this::settings)); root.addView(brand);
        video = new PlayerView(this); video.setBackgroundColor(Color.BLACK);
        root.addView(video,new LinearLayout.LayoutParams(-1,dp(210))); video.setVisibility(View.GONE);
        LinearLayout bar = horizontal(); playing = label("Your archive. Anywhere.",13,MUTED);
        bar.addView(playing,new LinearLayout.LayoutParams(0,-2,1));
        toggle = button("Play", () -> { if(controller != null) { if(controller.isPlaying()) controller.pause(); else controller.play(); } });
        bar.addView(toggle); bar.addView(button("Player", () -> video.setVisibility(video.getVisibility()==View.VISIBLE ? View.GONE : View.VISIBLE)));
        root.addView(bar);
        LinearLayout libraryHeader = horizontal();
        heading = label("Your library",28,INK); heading.setTypeface(null,Typeface.BOLD);
        libraryHeader.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
        sortButton = button("Sort by", this::showSort);
        libraryHeader.addView(sortButton);
        root.addView(libraryHeader);
        LinearLayout tools = horizontal();
        tools.addView(button("Back", () -> { filter=""; filterTitle=""; reload(); }));
        tools.addView(button("Refresh",this::reload));
        tools.addView(button("Play loaded", () -> playVideos(0)));
        tools.addView(button("Queue",this::showQueue)); root.addView(tools);
        status = label("Connect to your TubeArchivist server",12,MUTED); root.addView(status);
        ScrollView scroll = new ScrollView(this); LinearLayout content = column(); rows = column(); content.addView(rows);
        scroll.addView(content); root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout nav = horizontal();
        for(String tab : new String[]{"Videos","Playlists","Channels"}) nav.addView(button(tab, () -> { section=tab; filter=""; filterTitle=""; reload(); }),new LinearLayout.LayoutParams(0,dp(56),1));
        root.addView(nav); setContentView(root);
    }
    private void connect() {
        future = new MediaController.Builder(this,new SessionToken(this,new ComponentName(this,PlaybackService.class))).buildAsync();
        future.addListener(() -> {
            if (isDestroyed()) return;
            try { controller=future.get(); controller.addListener(listener); video.setPlayer(controller); updatePlayer();
                if(!pending.isEmpty()) { controller.setMediaItems(new ArrayList<>(pending),pendingIndex,0); controller.prepare(); controller.play(); pending.clear(); }
            } catch(Exception e) { toast("Unable to connect to playback service"); }
        },ContextCompat.getMainExecutor(this));
    }
    private void updatePlayer() {
        if(controller==null)return;
        CharSequence title=controller.getMediaMetadata().title;
        playing.setText(Objects.requireNonNullElse(title, "Your archive. Anywhere."));
        toggle.setText(controller.isPlaying()?"Pause":"Play");
    }
    private boolean showingVideos() {
        return section.equals("Videos") || !filter.isEmpty();
    }
    private boolean canSortVideos() {
        return showingVideos() && !filter.startsWith("playlist=");
    }
    private void showSort() {
        String[] options = new String[1 + SORT_LABELS.length * 2];
        options[0] = "Server default";
        for (int i = 0; i < SORT_LABELS.length; i++) {
            options[1 + i * 2] = SORT_LABELS[i] + " (descending)";
            options[2 + i * 2] = SORT_LABELS[i] + " (ascending)";
        }
        new AlertDialog.Builder(this)
            .setTitle("Sort by")
            .setSingleChoiceItems(options, sortChoice, (dialog, choice) -> {
                dialog.dismiss();
                if (choice == sortChoice) return;
                sortChoice = choice;
                getPreferences(MODE_PRIVATE).edit().putInt("video_sort", choice).apply();
                reload();
            })
            .setNegativeButton(android.R.string.cancel, null)
            .show();
    }
    private String endpoint(int p) {
        if (!showingVideos()) {
            return "api/" + (section.equals("Channels") ? "channel" : "playlist") + "/?page=" + p;
        }
        String path = "api/video/?page=" + p;
        if (!filter.isEmpty()) path += "&" + filter;
        if (canSortVideos() && sortChoice != 0) {
            path += "&sort=" + SORT_FIELDS[(sortChoice - 1) / 2]
                + "&order=" + (sortChoice % 2 == 0 ? "asc" : "desc");
        }
        return path;
    }
    private void reload() {
        generation++; busy=false; page=1; videos.clear(); rows.removeAllViews();
        heading.setText(filter.isEmpty()?section:filterTitle);
        sortButton.setVisibility(canSortVideos() ? View.VISIBLE : View.GONE);
        if(server.base().isEmpty()) { status.setText(R.string.open_settings_to_connect); return; }
        load();
    }
    private void load() {
        if(busy)return; busy=true;
        final int request=generation, requestedPage=page;
        final String path=endpoint(page); status.setText(R.string.loading_archive);
        io.execute(() -> {
            try {
                JSONObject response=server.get(path); JSONArray data=response.optJSONArray("data");
                if(data==null)throw new IllegalArgumentException("Unexpected API response. TubeArchivist 0.5+ is required.");
                JSONObject pagination=response.optJSONObject("paginate");
                JSONArray nextPages = pagination == null ? null : pagination.optJSONArray("next_pages");
                final boolean more=pagination!=null && (pagination.optInt("last_page",requestedPage)>requestedPage || (nextPages!=null && nextPages.length()>0));
                runOnUiThread(() -> {
                    if(request!=generation)return; busy=false;
                    View old=rows.findViewWithTag("more"); if(old!=null)rows.removeView(old);
                    for(int i=0;i<data.length();i++) {
                        JSONObject item=data.optJSONObject(i); if(item==null)continue;
                        if(showingVideos()) { int index=videos.size(); videos.add(item); videoRow(item,index); }
                        else collectionRow(item);
                    }
                    status.setText(data.length()==0?"No items found": "Page "+requestedPage+" · Tap a video to play · Hold to queue");
                    if(more) { Button next=button("Load more", () -> { if (!busy) { page++; load(); } }); next.setTag("more"); rows.addView(next); }
                });
            } catch(Exception e) { runOnUiThread(() -> { if(request!=generation)return; busy=false; status.setText(getString(R.string.archive_load_failed, e.getMessage())); page=requestedPage>1?requestedPage-1:1; }); }
        });
    }
    private void videoRow(JSONObject item,int index) {
        LinearLayout card=horizontal(); card.setPadding(dp(6),dp(10),dp(6),dp(10)); card.setBackgroundColor(PANEL);
        ImageView thumb=new ImageView(this); thumb.setScaleType(ImageView.ScaleType.CENTER_CROP); thumb.setBackgroundColor(BG);
        card.addView(thumb,new LinearLayout.LayoutParams(dp(112),dp(70))); image(thumb,item.optString("vid_thumb_url"));
        LinearLayout text=column(); TextView title=label(item.optString("title","Untitled video"),15,INK); title.setMaxLines(2); text.addView(title);
        JSONObject channel=item.optJSONObject("channel"), player=item.optJSONObject("player");
        text.addView(label((channel==null?"":channel.optString("channel_name"))+"  ·  "+(player==null?"":player.optString("duration_str")),11,MUTED));
        card.addView(text,new LinearLayout.LayoutParams(0,-2,1));
        card.setOnClickListener(v -> playVideos(index));
        card.setOnLongClickListener(v -> { try { if(controller==null)throw new IllegalStateException("Player is connecting"); controller.addMediaItem(media(item)); toast("Added to queue"); }catch(Exception e){toast(e.getMessage());} return true; });
        LinearLayout.LayoutParams layout=new LinearLayout.LayoutParams(-1,-2); layout.bottomMargin=dp(8); rows.addView(card,layout);
    }
    private void collectionRow(JSONObject item) {
        boolean channel=section.equals("Channels"); String prefix=channel?"channel":"playlist";
        String title=item.optString(prefix+"_name", "Untitled"); String id=item.optString(prefix+"_id");
        LinearLayout card=horizontal(); card.setPadding(dp(8),dp(12),dp(8),dp(12)); card.setBackgroundColor(PANEL);
        ImageView thumb=new ImageView(this); thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        card.addView(thumb,new LinearLayout.LayoutParams(dp(80),dp(64))); image(thumb,item.optString(channel?"channel_thumb_url":"playlist_thumbnail"));
        LinearLayout text=column(); text.addView(label(title,17,INK)); text.addView(label(channel?"Browse channel  →":"Open playlist  →",12,ACCENT)); card.addView(text);
        card.setOnClickListener(v -> { filter=prefix+"="+Uri.encode(id); filterTitle=title; reload(); });
        LinearLayout.LayoutParams layout=new LinearLayout.LayoutParams(-1,-2); layout.bottomMargin=dp(8); rows.addView(card,layout);
    }
    private void image(ImageView view,String path) {
        if(path.isEmpty())return;
        io.execute(() -> { try(Response r=server.client().newCall(new Request.Builder().url(server.resolve(path)).build()).execute()) {
            if(!r.isSuccessful() || r.body()==null)return;
            android.graphics.Bitmap bitmap=BitmapFactory.decodeStream(r.body().byteStream());
            runOnUiThread(() -> { if(!isDestroyed())view.setImageBitmap(bitmap); });
        }catch(Exception ignored){} });
    }
    private MediaItem media(JSONObject video) {
        String path=video.optString("media_url"); if(path.isEmpty())throw new IllegalArgumentException("Video has no media URL");
        JSONObject channel=video.optJSONObject("channel");
        return new MediaItem.Builder().setMediaId(video.optString("youtube_id")).setUri(server.resolve(path))
            .setMediaMetadata(new MediaMetadata.Builder().setTitle(video.optString("title"))
                .setArtist(channel==null?"":channel.optString("channel_name")).build()).build();
    }
    private void playVideos(int index) {
        if(videos.isEmpty()){toast("Open a channel or playlist to load videos first");return;}
        try {
            ArrayList<MediaItem> queue=new ArrayList<>(); for(JSONObject item:videos)queue.add(media(item));
            if(controller==null) { pending.clear(); pending.addAll(queue); pendingIndex=index; }
            else {controller.setMediaItems(queue,index,0); controller.prepare(); controller.play();}
            video.setVisibility(View.VISIBLE);
        }catch(Exception e){toast(e.getMessage());}
    }
    private void showQueue() {
        if(controller==null || controller.getMediaItemCount()==0){toast("Your queue is empty");return;}
        String[] names=new String[controller.getMediaItemCount()];
        Arrays.setAll(names, i -> (i==controller.getCurrentMediaItemIndex()?"▶  ":"")+controller.getMediaItemAt(i).mediaMetadata.title);
        new AlertDialog.Builder(this).setTitle("Now playing queue").setItems(names,(d,i)->{controller.seekToDefaultPosition(i);controller.play();})
            .setNeutralButton("Shuffle",(d,w)->controller.setShuffleModeEnabled(!controller.getShuffleModeEnabled()))
            .setNegativeButton("Clear",(d,w)->controller.clearMediaItems()).setPositiveButton("Close",null).show();
    }
    private void settings() {
        LinearLayout form=column(); form.setPadding(dp(24),dp(12),dp(24),dp(12));
        EditText address=new EditText(this); address.setSingleLine(); address.setHint("https://archive.example.com"); address.setInputType(17); address.setText(server.base()); form.addView(address);
        EditText token=new EditText(this); token.setSingleLine(); token.setHint("API token"); token.setInputType(129); token.setText(server.token()); form.addView(token);
        TextView help=label("Find your API token in TubeArchivist → Settings → Application. HTTP is supported for trusted local networks; use HTTPS elsewhere. Saving stops playback.",13,MUTED); form.addView(help);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Connect your archive").setView(form).setNegativeButton("Cancel",null).setPositiveButton("Save & connect",null).create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            try {
                server.save(address.getText().toString(),token.getText().toString());
                generation++;
                if(controller!=null){controller.stop();controller.clearMediaItems();}
                pending.clear(); dialog.dismiss(); reload();
            }catch(Exception e){toast(e.getMessage());}
        })); dialog.show();
    }
    private void toast(String message){Toast.makeText(this,message,Toast.LENGTH_LONG).show();}
    @Override protected void onDestroy(){
        generation++; video.setPlayer(null);
        if(controller!=null)controller.removeListener(listener);
        if(future!=null)MediaController.releaseFuture(future);
        io.shutdownNow(); super.onDestroy();
    }
}
