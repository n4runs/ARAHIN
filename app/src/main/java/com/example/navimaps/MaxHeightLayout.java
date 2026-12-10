package com.example.navimaps;

import android.content.Context;
import android.content.res.TypedArray;
import android.util.AttributeSet;
import android.widget.FrameLayout;

/**
 * FrameLayout yang tingginya dibatasi pecahan tinggi layar (app:maxHeightFraction).
 * Dipakai untuk sheet hasil pencarian & kartu rute: di HP kecil / teks besar isinya bisa digulir,
 * sehingga tombol penting di bawahnya (mis. MULAI) tidak pernah terdorong keluar layar.
 */
public class MaxHeightLayout extends FrameLayout {

    private float fraction = 0.5f;

    public MaxHeightLayout(Context c) {
        super(c);
    }

    public MaxHeightLayout(Context c, AttributeSet attrs) {
        super(c, attrs);
        TypedArray a = c.obtainStyledAttributes(attrs, R.styleable.MaxHeightLayout);
        fraction = a.getFloat(R.styleable.MaxHeightLayout_maxHeightFraction, fraction);
        a.recycle();
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int max = (int) (getResources().getDisplayMetrics().heightPixels * fraction);
        int mode = MeasureSpec.getMode(heightSpec);
        int size = MeasureSpec.getSize(heightSpec);
        if (mode == MeasureSpec.UNSPECIFIED || size > max) heightSpec = MeasureSpec.makeMeasureSpec(max, MeasureSpec.AT_MOST);
        super.onMeasure(widthSpec, heightSpec);
    }
}
