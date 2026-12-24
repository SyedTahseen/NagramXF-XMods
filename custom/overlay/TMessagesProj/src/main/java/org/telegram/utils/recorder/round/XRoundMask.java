package org.telegram.utils.recorder.round;

import android.opengl.GLES20;
import android.opengl.Matrix;
import android.util.Size;

import org.telegram.messenger.FileLog;

/**
 * Draws Telegram's video note mask (blurred corners and watermarks) over a frame that
 * MediaCodecVideoConvertor has already rendered. Must be used on the converter's GL thread.
 */
public final class XRoundMask {

    private final int size;
    private final float[] identity = new float[16];
    private RoundVideoOverlayRenderer renderer;
    private int texture;
    private boolean failed;

    public XRoundMask(int size) {
        this.size = size;
        Matrix.setIdentityM(identity, 0);
    }

    public void draw(long timeNs) {
        if (failed) {
            return;
        }
        int[] program = new int[1];
        int[] viewport = new int[4];
        int[] bound = new int[3];
        GLES20.glGetIntegerv(GLES20.GL_CURRENT_PROGRAM, program, 0);
        GLES20.glGetIntegerv(GLES20.GL_VIEWPORT, viewport, 0);
        for (int unit = 0; unit < bound.length; unit++) {
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + unit);
            GLES20.glGetIntegerv(GLES20.GL_TEXTURE_BINDING_2D, bound, unit);
        }
        boolean blend = GLES20.glIsEnabled(GLES20.GL_BLEND);
        try {
            if (renderer == null) {
                create();
            }
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture);
            GLES20.glCopyTexSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, 0, 0, size, size);
            // The offset keeps the first frame's timestamp non-zero for the temporal blur history.
            renderer.render(texture, identity, timeNs + 1_000_000_000L, size, size);
        } catch (Exception e) {
            failed = true;
            FileLog.e(e);
        }
        for (int unit = bound.length - 1; unit >= 0; unit--) {
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + unit);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, bound[unit]);
        }
        GLES20.glUseProgram(program[0]);
        GLES20.glViewport(viewport[0], viewport[1], viewport[2], viewport[3]);
        // TextureRenderer only sets this function when it enables blending, so restore it.
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA);
        if (blend) {
            GLES20.glEnable(GLES20.GL_BLEND);
        } else {
            GLES20.glDisable(GLES20.GL_BLEND);
        }
    }

    private void create() {
        int[] ids = new int[1];
        GLES20.glGenTextures(1, ids, 0);
        texture = ids[0];
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGB, size, size, 0,
                GLES20.GL_RGB, GLES20.GL_UNSIGNED_BYTE, null);
        RoundVideoOverlayRenderer.X_SAMPLER_2D.set(true);
        try {
            renderer = new RoundVideoOverlayRenderer(size, new Size(size, size), size, true);
        } finally {
            RoundVideoOverlayRenderer.X_SAMPLER_2D.set(false);
        }
    }

    public void release() {
        if (renderer != null) {
            renderer.release();
            renderer = null;
        }
        if (texture != 0) {
            GLES20.glDeleteTextures(1, new int[]{texture}, 0);
            texture = 0;
        }
    }
}
