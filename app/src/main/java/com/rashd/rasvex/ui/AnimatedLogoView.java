package com.rashd.rasvex.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.LinearInterpolator;

/**
 * RASVEX animated R logo: rotating neon-red arc, glowing ring and a bold white R.
 */
public class AnimatedLogoView extends View {

    private static final int RED = 0xFFFF3445;
    private static final int RED_GLOW = 0x66FF3445;
    private static final int DARK = 0xFF13090D;
    private static final int WHITE = 0xFFFFFFFF;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arcRect = new RectF();
    private float phase = 0f;
    private ValueAnimator animator;

    public AnimatedLogoView(Context context) {
        super(context);
        init();
    }

    public AnimatedLogoView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public AnimatedLogoView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        setContentDescription("RASVEX animated logo");
        animator = ValueAnimator.ofFloat(0f, 360f);
        animator.setDuration(4200L);
        animator.setRepeatCount(ValueAnimator.INFINITE);
        animator.setInterpolator(new LinearInterpolator());
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                phase = (Float) animation.getAnimatedValue();
                invalidate();
            }
        });
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float side = Math.min(getWidth(), getHeight());
        float cx = getWidth() / 2f;
        float cy = getHeight() / 2f;
        float radius = side * 0.43f;

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(DARK);
        canvas.drawCircle(cx, cy, radius, paint);

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(side * 0.045f);
        paint.setColor(RED_GLOW);
        canvas.drawCircle(cx, cy, radius * 1.03f, paint);

        paint.setColor(RED);
        paint.setStrokeWidth(side * 0.045f);
        paint.setStrokeCap(Paint.Cap.ROUND);
        arcRect.set(cx - radius * 0.88f, cy - radius * 0.88f, cx + radius * 0.88f, cy + radius * 0.88f);
        canvas.drawArc(arcRect, phase, 245f, false, paint);

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(WHITE);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTypeface(Typeface.create("sans-serif-black", Typeface.BOLD));
        paint.setTextSize(side * 0.43f);
        float baseline = cy - (paint.ascent() + paint.descent()) / 2f;
        canvas.drawText("R", cx, baseline, paint);

        paint.setColor(RED);
        canvas.drawCircle(cx + radius * 0.66f, cy - radius * 0.66f, side * 0.045f, paint);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (animator != null && !animator.isStarted()) animator.start();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (animator != null) animator.cancel();
        super.onDetachedFromWindow();
    }
}
