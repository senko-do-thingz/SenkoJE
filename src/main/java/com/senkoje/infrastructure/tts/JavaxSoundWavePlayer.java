package com.senkoje.infrastructure.tts;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.SourceDataLine;
import javax.sound.sampled.UnsupportedAudioFileException;

/**
 * Trình phát âm thanh WAV trong bộ nhớ dựa trên javax.sound.sampled (SourceDataLine),
 * hỗ trợ chuyển đổi sang PCM 16-bit khi cần và ngắt phát tức thì qua stop().
 */
final class JavaxSoundWavePlayer implements WaveAudioPlayer {

    private static final int CHUNK_SIZE_BYTES = 2048;

    private final AtomicReference<ActiveLine> activeLineRef = new AtomicReference<>();

    @Override
    public WavePlayResult play(byte[] wavBytes) {
        if (wavBytes == null || wavBytes.length == 0) {
            return new WavePlayResult(Outcome.FAILED, "Empty WAV payload");
        }

        // Dừng lượt phát WAV trước đó nếu còn đang chạy
        stop();

        AudioInputStream rawStream = null;
        AudioInputStream playStream = null;
        ActiveLine activeLine = null;
        try {
            rawStream = AudioSystem.getAudioInputStream(new ByteArrayInputStream(wavBytes));
            AudioFormat baseFormat = rawStream.getFormat();
            AudioFormat targetFormat = baseFormat;
            DataLine.Info lineInfo = new DataLine.Info(SourceDataLine.class, targetFormat);

            if (!AudioSystem.isLineSupported(lineInfo)) {
                int channels = Math.max(1, baseFormat.getChannels());
                float sampleRate = baseFormat.getSampleRate();
                if (sampleRate == AudioSystem.NOT_SPECIFIED || sampleRate <= 0f) {
                    sampleRate = 22050f;
                }
                targetFormat = new AudioFormat(
                        AudioFormat.Encoding.PCM_SIGNED,
                        sampleRate,
                        16,
                        channels,
                        channels * 2,
                        sampleRate,
                        false
                );
                playStream = AudioSystem.getAudioInputStream(targetFormat, rawStream);
                lineInfo = new DataLine.Info(SourceDataLine.class, targetFormat);
            } else {
                playStream = rawStream;
            }

            SourceDataLine line = (SourceDataLine) AudioSystem.getLine(lineInfo);
            activeLine = new ActiveLine(line);
            activeLineRef.set(activeLine);

            line.open(targetFormat);
            if (activeLine.isCancelled()) {
                return new WavePlayResult(Outcome.CANCELLED, "");
            }
            line.start();

            byte[] buffer = new byte[CHUNK_SIZE_BYTES];
            int bytesRead;
            while (!activeLine.isCancelled() && (bytesRead = playStream.read(buffer, 0, buffer.length)) != -1) {
                if (bytesRead == 0) {
                    continue;
                }
                if (activeLine.isCancelled()) {
                    return new WavePlayResult(Outcome.CANCELLED, "");
                }
                try {
                    line.write(buffer, 0, bytesRead);
                } catch (RuntimeException writeError) {
                    if (activeLine.isCancelled()) {
                        return new WavePlayResult(Outcome.CANCELLED, "");
                    }
                    throw writeError;
                }
            }

            if (activeLine.isCancelled()) {
                return new WavePlayResult(Outcome.CANCELLED, "");
            }

            try {
                line.drain();
            } catch (RuntimeException drainError) {
                if (activeLine.isCancelled()) {
                    return new WavePlayResult(Outcome.CANCELLED, "");
                }
                throw drainError;
            }

            if (activeLine.isCancelled()) {
                return new WavePlayResult(Outcome.CANCELLED, "");
            }
            return new WavePlayResult(Outcome.PLAYED, "");
        } catch (LineUnavailableException | IllegalArgumentException | SecurityException deviceError) {
            String message = deviceError.getMessage() == null
                    ? "Audio output device unavailable"
                    : deviceError.getMessage();
            return new WavePlayResult(Outcome.AUDIO_DEVICE_UNAVAILABLE, message);
        } catch (UnsupportedAudioFileException | IOException decodeError) {
            String message = decodeError.getMessage() == null
                    ? "Failed to decode WAV audio"
                    : decodeError.getMessage();
            return new WavePlayResult(Outcome.FAILED, message);
        } finally {
            if (activeLine != null) {
                activeLineRef.compareAndSet(activeLine, null);
                activeLine.closeQuietly();
            }
            closeStreamQuietly(playStream);
            if (rawStream != playStream) {
                closeStreamQuietly(rawStream);
            }
        }
    }

    @Override
    public void stop() {
        ActiveLine current = activeLineRef.getAndSet(null);
        if (current != null) {
            current.cancel();
        }
    }

    private static void closeStreamQuietly(AudioInputStream stream) {
        if (stream == null) {
            return;
        }
        try {
            stream.close();
        } catch (IOException ignored) {
            // Bỏ qua lỗi đóng luồng bộ nhớ khi kết thúc phát âm
        }
    }

    private static final class ActiveLine {
        private final SourceDataLine line;
        private final AtomicBoolean cancelled = new AtomicBoolean(false);
        private final Object closeLock = new Object();
        private boolean closed = false;

        private ActiveLine(SourceDataLine line) {
            this.line = line;
        }

        boolean isCancelled() {
            return cancelled.get() || Thread.currentThread().isInterrupted();
        }

        void cancel() {
            cancelled.set(true);
            closeQuietly();
        }

        void closeQuietly() {
            synchronized (closeLock) {
                if (closed) {
                    return;
                }
                closed = true;
                try {
                    line.stop();
                } catch (RuntimeException ignored) {
                    // Đảm bảo dọn dẹp tiếp tục dù tuyến âm thanh chưa mở
                }
                try {
                    line.flush();
                } catch (RuntimeException ignored) {
                    // Bỏ qua lỗi xả đệm khi đóng tuyến
                }
                try {
                    line.close();
                } catch (RuntimeException ignored) {
                    // Bỏ qua lỗi đóng tuyến âm thanh
                }
            }
        }
    }
}
