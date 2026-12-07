package tv.konomi.marugoto;

import android.content.Context;

import androidx.annotation.OptIn;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.Tracks;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.hls.HlsManifest;
import androidx.media3.exoplayer.hls.HlsMediaSource;
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@OptIn(markerClass = UnstableApi.class)
final class MosaicPlayback implements Player.Listener {
    static final int TILE_COUNT = 9;
    private static final Pattern AUDIO_PLAYLIST = Pattern.compile("index_audio([0-8])\\.m3u8");

    record Station(String name, String formatId) {}
    private record AudioTrack(Tracks.Group group, int index) {
        TrackSelectionOverride override() {
            return new TrackSelectionOverride(group.getMediaTrackGroup(), index);
        }
    }

    interface Listener {
        void onStationsChanged(List<Station> stations, int selectedTile);
        void onPlaybackStateChanged(int state);
        void onPlaybackError(PlaybackException error);
    }

    private final ExoPlayer player;
    private final Listener listener;
    private List<Station> stations = Collections.emptyList();
    private HlsMultivariantPlaylist playlist;
    private String preferredStation;
    // True when the viewer deselected every station: no audio track is loaded and nothing is heard.
    private boolean muted;
    private int selectedTile = -1;

    MosaicPlayback(Context context, Connection connection,
                   String preferredStation, boolean muted, Listener listener) {
        this.preferredStation = preferredStation;
        this.muted = muted;
        this.listener = listener;
        // The server may spend up to 20 seconds preparing a new mosaic.
        DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory()
                .setConnectTimeoutMs(8_000)
                .setReadTimeoutMs(25_000);
        player = new ExoPlayer.Builder(context).build();
        player.setAudioAttributes(AudioAttributes.DEFAULT, true);
        player.setVolume(0);
        if (muted) {
            // Start silent without fetching any audio rendition when the last session ended deselected.
            player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true).build());
        }
        player.addListener(this);
        player.setMediaSource(new HlsMediaSource.Factory(http).createMediaSource(
                new MediaItem.Builder()
                        .setUri(connection.playlistUrl())
                        .setMimeType(MimeTypes.APPLICATION_M3U8)
                        .build()));
    }

    void start() {
        player.prepare();
        player.play();
    }

    Player player() {
        return player;
    }

    String preferredStation() {
        return preferredStation;
    }

    void release() {
        player.removeListener(this);
        player.release();
    }

    boolean muted() {
        return muted;
    }

    void select(Station station) {
        preferredStation = station.name();
        muted = false;
        synchronizeAudio(player.getCurrentTracks());
    }

    /** Stops every station's audio while keeping the last station as the focus target. */
    void deselect() {
        muted = true;
        synchronizeAudio(player.getCurrentTracks());
    }

    @Override
    public void onEvents(Player player, Player.Events events) {
        if (events.contains(Player.EVENT_TIMELINE_CHANGED)
                || events.contains(Player.EVENT_TRACKS_CHANGED)) {
            synchronizeAudio(player.getCurrentTracks());
        }
    }

    @Override
    public void onPlaybackStateChanged(int state) {
        listener.onPlaybackStateChanged(state);
    }

    @Override
    public void onPlayerError(PlaybackException error) {
        listener.onPlaybackError(error);
    }

    private void synchronizeAudio(Tracks tracks) {
        boolean newPlaylist = false;
        if (player.getCurrentManifest() instanceof HlsManifest manifest
                && manifest.multivariantPlaylist != playlist) {
            playlist = manifest.multivariantPlaylist;
            stations = readStations(playlist.audios);
            newPlaylist = true;
        }

        AudioTrack target = null;
        int targetTile = -1;
        for (int i = 0; !muted && i < stations.size(); i++) {
            Station station = stations.get(i);
            if (station == null) continue;
            AudioTrack track = findTrack(tracks, station);
            if (track == null) continue;
            if (target == null || station.name().equals(preferredStation)) {
                target = track;
                targetTile = i;
            }
            if (station.name().equals(preferredStation)) break;
        }

        boolean targetIsSelected = target != null && target.group().isTrackSelected(target.index());
        // Keep the previous or default rendition silent until the intended track is selected.
        player.setVolume(targetIsSelected ? 1f : 0f);
        var parameters = player.getTrackSelectionParameters();
        var updated = parameters.buildUpon();
        boolean changed = false;
        // Deselected: stop loading any audio rendition instead of only turning the volume down.
        if (muted != parameters.disabledTrackTypes.contains(C.TRACK_TYPE_AUDIO)) {
            updated.setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, muted);
            changed = true;
        }
        if (target != null) {
            TrackSelectionOverride override = target.override();
            if (!override.equals(parameters.overrides.get(override.mediaTrackGroup))) {
                updated.setOverrideForType(override);
                changed = true;
            }
        }
        if (changed) player.setTrackSelectionParameters(updated.build());

        if (newPlaylist || selectedTile != targetTile) {
            selectedTile = targetTile;
            listener.onStationsChanged(stations, selectedTile);
        }
    }

    private static List<Station> readStations(List<HlsMultivariantPlaylist.Rendition> renditions) {
        List<Station> stations = new ArrayList<>(Collections.nCopies(TILE_COUNT, null));
        for (HlsMultivariantPlaylist.Rendition rendition : renditions) {
            if (!"stations".equals(rendition.groupId) || rendition.url == null) continue;
            String path = rendition.url.getLastPathSegment();
            if (path == null) continue;
            Matcher matcher = AUDIO_PLAYLIST.matcher(path);
            if (matcher.matches()) {
                int position = Integer.parseInt(matcher.group(1));
                stations.set(position, new Station(rendition.name, rendition.format.id));
            }
        }
        return Collections.unmodifiableList(stations);
    }

    private static AudioTrack findTrack(Tracks tracks, Station station) {
        for (Tracks.Group group : tracks.getGroups()) {
            if (group.getType() != C.TRACK_TYPE_AUDIO) continue;
            for (int index = 0; index < group.length; index++) {
                Format format = group.getTrackFormat(index);
                if (group.isTrackSupported(index) && (station.name().equals(format.label)
                        || (station.formatId() != null && station.formatId().equals(format.id)))) {
                    return new AudioTrack(group, index);
                }
            }
        }
        return null;
    }
}
