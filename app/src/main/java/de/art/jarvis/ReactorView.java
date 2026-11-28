package de.art.jarvis;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

/**
 * Der große runde Sprechen-Knopf: gelber Blitz auf Schwarz.
 * Bereit leuchtet, Zuhören pulsiert, Nachdenken hat einen violetten Ring, Sprechen eine gelbe Ringwelle.
 */
public class ReactorView extends View {
    public enum Mode { OFF, IDLE, LISTENING, THINKING, SPEAKING }

    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pulsePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint boltPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint facePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sparkPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path boltPath = new Path();
    private final Path sparkPath = new Path();
    private final RectF arcRect = new RectF();
    private final long start = SystemClock.uptimeMillis();

    private Mode mode = Mode.OFF;
    private int color;
    private ValueAnimator colorAnimator;
    private float level;
    private float targetLevel;
    private String label = "STARTEN";

    private RadialGradient glowShader;
    private int shaderColor;
    private float shaderRadius;

    public ReactorView(Context context) {
        this(context, null);
    }

    public ReactorView(Context context, AttributeSet attrs) {
        super(context, attrs);
        color = Palette.off(context);
        ringPaint.setStyle(Paint.Style.STROKE);
        pulsePaint.setStyle(Paint.Style.STROKE);
        boltPaint.setStyle(Paint.Style.FILL);
        boltPaint.setColor(BOLT);
        facePaint.setStyle(Paint.Style.FILL);
        facePaint.setColor(FACE);
        facePaint.setStrokeCap(Paint.Cap.ROUND);
        sparkPaint.setStyle(Paint.Style.FILL);
        sparkPaint.setColor(BOLT);
        setClickable(true);
        setFocusable(true);
        setContentDescription("Blitzchen starten");
    }

    /** Zustand setzen; die Farbe geht weich über. */
    public void setMode(Mode m, String newLabel) {
        label = newLabel;
        setContentDescription(newLabel);
        if (m == mode) {
            invalidate();
            return;
        }
        mode = m;
        if (m != Mode.LISTENING) targetLevel = 0f;
        int to = colorFor(m);
        if (colorAnimator != null) colorAnimator.cancel();
        colorAnimator = ValueAnimator.ofArgb(color, to);
        colorAnimator.setDuration(380);
        colorAnimator.setInterpolator(new DecelerateInterpolator());
        colorAnimator.addUpdateListener(a -> {
            color = (int) a.getAnimatedValue();
            invalidate();
        });
        colorAnimator.start();
    }

    /** Lautstärke der Stimme beim Zuhören (0 … 1). */
    public void setLevel(float l) {
        targetLevel = Math.max(0f, Math.min(1f, l));
    }

    private int colorFor(Mode m) {
        Context c = getContext();
        switch (m) {
            case IDLE: return c.getColor(R.color.state_idle);
            case LISTENING: return c.getColor(R.color.state_listening);
            case THINKING: return c.getColor(R.color.state_thinking);
            case SPEAKING: return c.getColor(R.color.state_speaking);
            default: return c.getColor(R.color.state_off);
        }
    }

    @Override
    public void setPressed(boolean pressed) {
        boolean was = isPressed();
        super.setPressed(pressed);
        if (was != pressed) {
            animate().scaleX(pressed ? 0.95f : 1f).scaleY(pressed ? 0.95f : 1f)
                    .setDuration(pressed ? 90 : 160).start();
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int w = MeasureSpec.getSize(widthMeasureSpec);
        int h = MeasureSpec.getSize(heightMeasureSpec);
        int size = Math.min(w, h);
        if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) size = h;
        if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED) size = w;
        int max = Math.round(320 * getResources().getDisplayMetrics().density);
        size = Math.min(size, max);
        setMeasuredDimension(size, size);
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility == VISIBLE) invalidate();
    }

    private static final int BOLT = 0xFFFFE600;
    private static final int FACE = 0xFF1A1400;

    @Override
    protected void onDraw(Canvas canvas) {
        float t = (SystemClock.uptimeMillis() - start) / 1000f;
        float cx = getWidth() / 2f;
        float cy = getHeight() / 2f;
        float r = Math.min(cx, cy) * 0.94f;
        if (r <= 0) return;

        level += (targetLevel - level) * 0.25f;
        boolean off = mode == Mode.OFF;
        boolean listen = mode == Mode.LISTENING;
        boolean think = mode == Mode.THINKING;
        boolean speak = mode == Mode.SPEAKING;
        float breathe = off ? 0f : (float) (0.5 + 0.5 * Math.sin(t * (listen ? 3.4 : speak ? 2.2 : 1.6)));
        int glow = think ? color : BOLT;
        ensureShaders(r, glow);

        if (!off) {
            float energy = listen ? 0.55f + 0.45f * Math.max(level, breathe)
                    : speak ? 0.4f + 0.35f * breathe
                    : think ? 0.35f
                    : 0.42f + 0.18f * breathe;
            glowPaint.setShader(glowShader);
            glowPaint.setAlpha((int) (255 * energy));
            canvas.drawCircle(cx, cy, r, glowPaint);
        }

        if (speak) {
            for (int i = 0; i < 3; i++) {
                float phase = ((t * 0.7f) + i * 0.33f) % 1f;
                pulsePaint.setStrokeWidth(r * 0.035f);
                pulsePaint.setColor(withAlpha(BOLT, (int) (200 * (1f - phase))));
                canvas.drawCircle(cx, cy, r * (0.62f + 0.34f * phase), pulsePaint);
            }
        } else if (listen) {
            float phase = (float) (0.5 + 0.5 * Math.sin(t * 4.2));
            pulsePaint.setStrokeWidth(r * (0.03f + 0.02f * level));
            pulsePaint.setColor(withAlpha(BOLT, (int) (90 + 120 * phase)));
            canvas.drawCircle(cx, cy, r * (0.72f + 0.08f * phase + 0.06f * level), pulsePaint);
        }

        if (think) {
            float ringR = r * 0.78f;
            ringPaint.setStrokeWidth(r * 0.06f);
            ringPaint.setColor(withAlpha(color, 235));
            canvas.drawCircle(cx, cy, ringR, ringPaint);
        }

        float boltScale = r * (0.70f + (listen ? 0.05f * breathe : 0f));
        boltPaint.setAlpha(off ? 120 : 255);
        sparkPaint.setAlpha(off ? 80 : 255);
        facePaint.setAlpha(off ? 140 : 255);
        drawBolt(canvas, cx, cy, boltScale);

        // Genau EIN geplanter Takt: Ruft jemand von außen invalidate() (die Startseite aktualisiert sich laufend),
        // darf daraus keine zweite Schleife werden. Mit postInvalidateDelayed stapelten sich die Schleifen –
        // gemessen 55 statt 30 Bilder/s beim Zuhören (Build 109).
        removeCallbacks(tick);
        if (getWindowVisibility() == VISIBLE && isAttachedToWindow()) {
            long gap = frameGapMs(mode);
            if (gap <= 0) postInvalidateOnAnimation();
            else postDelayed(tick, gap);
        }
    }

    private final Runnable tick = this::invalidate;

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(tick);
        super.onDetachedFromWindow();
    }

    /**
     * Pause bis zum nächsten Bild. Gemessen auf Arts S24 Ultra (Build 107): Der Knopf zeichnete im Ruhezustand
     * durchgehend 61 Bilder pro Sekunde, die App lag dabei bei 27 % CPU, und das Display kam nicht in seine
     * sparsame niedrige Bildrate. Langsame Drehungen (6–60 °/s) und das Atmen brauchen das nicht: aus 12, bereit
     * und zuhören 30 Bilder pro Sekunde. Nur Nachdenken (220 °/s) und Sprechen bleiben flüssig.
     */
    static long frameGapMs(Mode m) {
        switch (m) {
            case THINKING:
            case SPEAKING:
                return 0;
            case OFF:
                return 83;
            default:
                return 33;
        }
    }

    /** Schein nur neu bauen, wenn sich Farbe oder Größe ändert. */
    private void ensureShaders(float r, int glow) {
        if (glowShader != null && shaderColor == glow && shaderRadius == r) return;
        float cx = getWidth() / 2f;
        float cy = getHeight() / 2f;
        glowShader = new RadialGradient(cx, cy, r,
                new int[]{withAlpha(glow, 150), withAlpha(glow, 50), withAlpha(glow, 0)},
                new float[]{0.15f, 0.55f, 1f}, Shader.TileMode.CLAMP);
        shaderColor = glow;
        shaderRadius = r;
    }

    /** Blitz mit Gesicht und zwei Funken. s ist die halbe Höhe der Figur. */
    private void drawBolt(Canvas canvas, float cx, float cy, float s) {
        float[][] p = {
                {0.22f, -0.86f},
                {-0.22f, -0.05f},
                {0.08f, -0.05f},
                {-0.32f, 0.90f},
                {0.48f, -0.16f},
                {0.12f, -0.16f},
                {0.52f, -0.80f},
        };
        boltPath.reset();
        boltPath.moveTo(cx + p[0][0] * s, cy + p[0][1] * s);
        for (int i = 1; i < p.length; i++) {
            boltPath.lineTo(cx + p[i][0] * s, cy + p[i][1] * s);
        }
        boltPath.close();
        canvas.drawPath(boltPath, boltPaint);
        canvas.drawCircle(cx - 0.06f * s, cy - 0.28f * s, s * 0.055f, facePaint);
        canvas.drawCircle(cx + 0.16f * s, cy - 0.34f * s, s * 0.055f, facePaint);
        facePaint.setStyle(Paint.Style.STROKE);
        facePaint.setStrokeWidth(s * 0.04f);
        arcRect.set(cx - 0.08f * s, cy - 0.22f * s, cx + 0.22f * s, cy + 0.02f * s);
        canvas.drawArc(arcRect, 18f, 146f, false, facePaint);
        facePaint.setStyle(Paint.Style.FILL);
        sparkPaint.setColor(BOLT);
        drawSpark(canvas, cx + 0.62f * s, cy - 0.78f * s, s * 0.11f);
        drawSpark(canvas, cx + 0.82f * s, cy - 0.50f * s, s * 0.07f);
    }

    private void drawSpark(Canvas canvas, float x, float y, float r) {
        sparkPath.reset();
        sparkPath.moveTo(x, y - r);
        sparkPath.lineTo(x + r * 0.28f, y - r * 0.28f);
        sparkPath.lineTo(x + r, y);
        sparkPath.lineTo(x + r * 0.28f, y + r * 0.28f);
        sparkPath.lineTo(x, y + r);
        sparkPath.lineTo(x - r * 0.28f, y + r * 0.28f);
        sparkPath.lineTo(x - r, y);
        sparkPath.lineTo(x - r * 0.28f, y - r * 0.28f);
        sparkPath.close();
        canvas.drawPath(sparkPath, sparkPaint);
    }

    private static int withAlpha(int c, int alpha) {
        return Color.argb(Math.max(0, Math.min(255, alpha)), Color.red(c), Color.green(c), Color.blue(c));
    }
}
