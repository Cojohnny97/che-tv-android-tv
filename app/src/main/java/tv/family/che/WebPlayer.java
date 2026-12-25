package tv.family.che;

import android.os.Looper;

import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.PlaybackParameters;
import androidx.media3.common.Player;
import androidx.media3.common.SimpleBasePlayer;
import androidx.media3.common.util.UnstableApi;

import com.google.common.collect.ImmutableList;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;

/** Presents the video on the web page as a normal Android player, for the standard controls. */
@OptIn(markerClass = UnstableApi.class)
final class WebPlayer extends SimpleBasePlayer {
    static final long SEEK_MS = 10_000;

    private final PlayerBridge bridge;
    private boolean ready, playWhenReady, live;
    private int playbackState = Player.STATE_IDLE;
    private long positionMs, durationMs, bufferedMs;
    private float speed = 1;

    WebPlayer(PlayerBridge bridge) {
        super(Looper.getMainLooper());
        this.bridge = bridge;
    }

    void update(PlayerBridge.State s) {
        ready = true;
        playWhenReady = s.isRunning();
        playbackState = "ended".equals(s.name) ? Player.STATE_ENDED
                : "buffering".equals(s.name) ? Player.STATE_BUFFERING : Player.STATE_READY;
        positionMs = s.positionMs;
        durationMs = s.durationMs;
        bufferedMs = Math.max(s.positionMs, s.bufferedMs);
        live = s.live;
        speed = s.speed > 0 ? s.speed : 1;
        invalidateState();
    }

    void reset() {
        ready = playWhenReady = false;
        playbackState = Player.STATE_IDLE;
        positionMs = 0;
        invalidateState();
    }

    @Override protected State getState() {
        State.Builder state = new State.Builder();
        if (!ready) return state.build();
        boolean seekable = !live && durationMs > 0;
        Player.Commands.Builder commands = new Player.Commands.Builder().addAll(
                Player.COMMAND_PLAY_PAUSE, Player.COMMAND_GET_CURRENT_MEDIA_ITEM, Player.COMMAND_GET_TIMELINE);
        if (seekable) {
            commands.addAll(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM, Player.COMMAND_SEEK_BACK,
                    Player.COMMAND_SEEK_FORWARD, Player.COMMAND_SEEK_TO_DEFAULT_POSITION,
                    Player.COMMAND_SET_SPEED_AND_PITCH);
        }
        MediaItemData item = new MediaItemData.Builder("video")
                .setDurationUs(seekable ? durationMs * 1000 : C.TIME_UNSET)
                .setIsSeekable(seekable)
                .setIsDynamic(live)
                .build();
        boolean moving = playWhenReady && playbackState == Player.STATE_READY;
        return state.setAvailableCommands(commands.build())
                .setPlaylist(ImmutableList.of(item))
                .setPlayWhenReady(playWhenReady, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
                .setPlaybackState(playbackState)
                .setPlaybackParameters(new PlaybackParameters(speed))
                .setSeekBackIncrementMs(SEEK_MS)
                .setSeekForwardIncrementMs(SEEK_MS)
                .setContentPositionMs(moving ? PositionSupplier.getExtrapolating(positionMs, speed)
                        : PositionSupplier.getConstant(positionMs))
                .setContentBufferedPositionMs(PositionSupplier.getConstant(bufferedMs))
                .build();
    }

    @Override protected ListenableFuture<?> handleSetPlayWhenReady(boolean play) {
        positionMs = getCurrentPosition();
        playWhenReady = play;
        bridge.send(play ? "play" : "pause");
        return Futures.immediateVoidFuture();
    }

    @Override protected ListenableFuture<?> handleSeek(int index, long position, int command) {
        positionMs = position == C.TIME_UNSET ? 0 : position;
        bridge.send("seek:" + positionMs / 1000f);
        return Futures.immediateVoidFuture();
    }

    @Override protected ListenableFuture<?> handleSetPlaybackParameters(PlaybackParameters parameters) {
        positionMs = getCurrentPosition();
        speed = parameters.speed;
        bridge.send("rate:" + speed);
        return Futures.immediateVoidFuture();
    }
}
