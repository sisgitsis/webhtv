package com.fongmi.android.tv.ui.custom;

import android.content.Context;
import android.graphics.Matrix;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;

import androidx.appcompat.widget.AppCompatImageView;

/**
 * MiTao hero image: fills the view and crops with a top-weighted
 * anchor (the design's object-position: 50% 22%) instead of a plain
 * center crop, so faces near the top of a poster are not cut off.
 * Load the bitmap WITHOUT a bitmap-level crop transformation (plain
 * Glide into()), or the matrix has nothing left to anchor.
 */
public class HeroImageView extends AppCompatImageView {

    private static final float ANCHOR_Y = 0.22f;

    public HeroImageView(Context context) {
        super(context);
        init();
    }

    public HeroImageView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public HeroImageView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        setScaleType(ScaleType.MATRIX);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        updateMatrix();
    }

    @Override
    public void setImageDrawable(Drawable drawable) {
        super.setImageDrawable(drawable);
        updateMatrix();
    }

    private void updateMatrix() {
        Drawable d = getDrawable();
        int vw = getWidth(), vh = getHeight();
        if (d == null || vw == 0 || vh == 0) return;
        int iw = d.getIntrinsicWidth(), ih = d.getIntrinsicHeight();
        if (iw <= 0 || ih <= 0) return;
        float scale = Math.max((float) vw / iw, (float) vh / ih);
        float dx = (vw - iw * scale) / 2f;
        float dy = -(ih * scale - vh) * ANCHOR_Y;
        Matrix matrix = new Matrix();
        matrix.setScale(scale, scale);
        matrix.postTranslate(dx, dy);
        setImageMatrix(matrix);
    }
}
