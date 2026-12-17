package cn.danmaku;

import java.util.Collection;
import java.util.concurrent.ThreadLocalRandom;
import static cn.danmaku.Barrage.Motion.*;

/** Units are fractions of half the visible height at FOV 70. +x is right, +y is up. */
final class Tracks {
    static final double EDGE = 5.3, STEP = .036, PIXEL = .009;
    record Box(double x, double y, double scale) {}

    static final class Flight {
        final Barrage message;
        final Barrage.Line line;
        final double halfWidth, halfHeight, amplitude, size;
        private double y;
        double y() { return y; }
        double distance;

        Flight(Barrage message, Renderer.View view) {
            double radius = view.band().radius();
            this.message = message;
            this.y = view.band().center();
            line = view.names() ? message.named() : message.plain();
            double requested = view.viewingSize(message.size());
            double max = requested * (message.motion() == ZOOM ? 1.85 : 1);
            double wave = switch (message.motion()) {
                case ARC -> .10;
                case WAVE -> .072;
                default -> 0;
            };
            // Preserve legacy auto-fit only in original mode. Explicit viewer sizes
            // take priority in narrow bands, with the whole row reserved for them.
            double fit = view.sizeMode() == Profile.SizeMode.ORIGINAL ? Math.min(1, radius / (.05 * max)) : 1;
            size = requested * fit;
            amplitude = Math.min(wave, Math.max(0, radius - .05 * max * fit));
            halfHeight = .05 * max * fit + amplitude;
            halfWidth = .5 * line.pixels() * PIXEL * max * fit;
        }

        double x() { return EDGE + halfWidth - distance; }
        boolean done() { return distance >= 2 * (EDGE + halfWidth); }

        Box at() {
            double t = Math.clamp(distance / (2 * (EDGE + halfWidth)), 0, 1);
            double offset = switch (message.motion()) {
                case ARC -> amplitude * (8 * t * (1 - t) - 1);
                case WAVE -> amplitude * Math.sin(4 * Math.PI * t);
                default -> 0;
            };
            double scale = size;
            if (message.motion() == ZOOM) scale *= 1 + .85 * Math.pow(Math.sin(Math.PI * t), 4);
            return new Box(x(), y + offset, scale);
        }
    }

    static Flight place(Barrage b, Renderer.View view, Collection<Flight> flying) {
        Region.Band band = view.band();
        Flight f = new Flight(b, view);
        double room = Math.max(0, band.radius() - f.halfHeight);
        double high = band.center() + room, low = band.center() - room;
        double preferred = band.random() ? low + ThreadLocalRandom.current().nextDouble() * room * 2
            : switch (band.anchor()) {
                case TOP -> high;
                case CENTER -> band.center();
                case BOTTOM -> low;
            };

        // Prefer a vacant lane. Reuse a row only if no empty row remains and
        // its last message has cleared the entrance. All flights share speed.
        for (int pass = 0; pass < 2; pass++) {
            boolean reuse = pass == 1;
            if (free(f, preferred, flying, reuse)) {
                f.y = preferred;
                return f;
            }
            double best = Double.POSITIVE_INFINITY;
            // The nearest open interval begins at an occupied rectangle's edge.
            for (Flight other : flying) {
                if (reuse && cleared(other)) continue;
                double gap = f.halfHeight + other.halfHeight + .024;
                for (int side = -1; side <= 1; side += 2) {
                    double y = other.y + side * gap;
                    double distance = Math.abs(preferred - y);
                    if (y >= low && y <= high && distance < best && free(f, y, flying, reuse)) {
                        best = distance;
                        f.y = y;
                    }
                }
            }
            if (Double.isFinite(best)) return f;
        }
        return null;
    }

    private static boolean cleared(Flight f) { return f.x() + f.halfWidth + .12 <= EDGE; }

    private static boolean free(Flight f, double y, Collection<Flight> flying, boolean reuse) {
        for (Flight other : flying) {
            if (reuse && cleared(other)) continue;
            if (Math.abs(y - other.y) + 1e-9 < f.halfHeight + other.halfHeight + .024) return false;
        }
        return true;
    }
}
