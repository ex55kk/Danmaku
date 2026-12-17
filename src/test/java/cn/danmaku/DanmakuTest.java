package cn.danmaku;

import java.nio.file.*;
import java.util.*;
import java.util.logging.Logger;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;
import static cn.danmaku.Barrage.Motion.*;

class DanmakuTest {
    @TempDir Path folder;

    @Test void unicodeAndLiteralMarkup() {
        assertEquals("你A🙂！", Barrage.check("你A🙂！",4));
        assertThrows(IllegalArgumentException.class, () -> Barrage.check("你A🙂！",3));
        for (String s : List.of("a\nb","§k","x\u202Ey","\u0001","\uD800","  "))
            assertThrows(IllegalArgumentException.class, () -> Barrage.check(s,50));
        String value = "<click:run_command:'/op x'>x</click>";
        var result = Barrage.paint(value, List.of(0xFFFFFF), false);
        assertEquals(value, PlainTextComponentSerializer.plainText().serialize(result));
        assertNull(result.clickEvent());
    }

    @Test void rgbAndGradient() {
        assertEquals(0x12FFBB, Barrage.rgb("#12ffBb"));
        assertThrows(IllegalArgumentException.class, () -> Barrage.rgb("#FF00GG"));
        var c = Barrage.paint("a\u0301中🙂ab", List.of(0xFF0000,0x00FF00,0x0000FF), true).children();
        assertEquals(5, c.size());
        assertEquals(255, c.getFirst().color().value());
        assertEquals(0x00FF00, c.get(2).color().value());
        assertEquals(0xFF0000, c.getLast().color().value());
        assertTrue(c.get(1).color().green() > 0 && c.get(1).color().blue() > 0);
    }

    @Test void independentCooldownAndRate() {
        Gate gate = new Gate();
        UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        gate.admit(a,0,3,2);
        gate.admit(b,1,3,2);
        assertThrows(IllegalArgumentException.class, () -> gate.admit(a,2,0,2));
        assertThrows(IllegalArgumentException.class, () -> gate.admit(a,2999,3,2));
        gate.admit(a,3000,3,2);
        gate.admit(a,3001,0,2);
        assertThrows(IllegalArgumentException.class, () -> gate.admit(a,5000,5,2));
    }

    private static Renderer.View original(Region.Band band, boolean names) {
        return new Renderer.View(true, band, 1, names, Profile.SizeMode.ORIGINAL, 1);
    }

    @Test void independentViewingSizes() {
        var p = new Profile();
        var untouched = p.view();
        p.setViewingSize(Profile.SizeMode.MULTIPLY, "0.5");
        var half = p.view();
        p.setViewingSize(Profile.SizeMode.FIXED, "0.5");
        var tiny = p.view();
        for (double size : List.of(.5, .75, 1., 1.4, 2.)) {
            var msg = Barrage.make("A", "弹幕", size, List.of(0xFFFFFF), false, SCROLL);
            var normal = Tracks.place(msg, untouched, List.of());
            var scaled = Tracks.place(msg, half, List.of());
            var fixed = Tracks.place(msg, tiny, List.of());
            assertEquals(size, normal.at().scale());
            assertEquals(size * .5, scaled.at().scale());
            assertEquals(normal.halfWidth / 2, scaled.halfWidth);
            assertEquals(.5, fixed.at().scale());
            assertSame(msg, fixed.message);
        }
    }

    @Test void exactSizesAndInvalidInputs() {
        var p = new Profile();
        var msg = Barrage.make("A", "弹幕", 2, List.of(0xFFFFFF), false, SCROLL);
        p.setViewingSize(Profile.SizeMode.MULTIPLY, "0.1");
        assertEquals(.2, Tracks.place(msg, p.view(), List.of()).size);
        p.setViewingSize(Profile.SizeMode.MULTIPLY, "5");
        assertEquals(10., Tracks.place(msg, p.view(), List.of()).size);
        p.setViewingSize(Profile.SizeMode.FIXED, "0.05");
        assertEquals(.05, Tracks.place(msg, p.view(), List.of()).size);
        p.setViewingSize(Profile.SizeMode.FIXED, "5");
        assertEquals(5., Tracks.place(msg, p.view(), List.of()).size);
        for (var invalid : List.of("0.01","NaN","Infinity","-1","5.01","abc")) {
            assertThrows(IllegalArgumentException.class, () -> p.setViewingSize(Profile.SizeMode.MULTIPLY,invalid));
            assertThrows(IllegalArgumentException.class, () -> p.setViewingSize(Profile.SizeMode.FIXED,invalid));
        }
        assertThrows(IllegalArgumentException.class, () -> p.setViewingSize(Profile.SizeMode.MULTIPLY,"0.05"));
        assertEquals(Profile.SizeMode.FIXED, p.sizeMode);
        assertEquals(5., p.fixedSize);
        assertEquals(5., p.multiplier);
    }

    @Test void boundsAndRegions() {
        for (var region : Region.values()) for (var motion : Barrage.Motion.values()) {
            var b = Barrage.make("A", "你好",1,List.of(0),false,motion);
            var band = region.band(new Profile());
            var f = Tracks.place(b,original(band,false),List.of());
            assertTrue(f.x() > Tracks.EDGE);
            double previous = Double.POSITIVE_INFINITY;
            while (!f.done()) {
                var frame = f.at();
                assertTrue(frame.x() < previous);
                assertTrue(Math.abs(frame.y()-band.center()) + .05 * frame.scale() <= band.radius() + 1e-9);
                previous = frame.x();
                f.distance += Tracks.STEP;
            }
            assertTrue(f.x() <= -Tracks.EDGE);
        }
    }

    @Test void laneSpacingAndRelease() {
        var shortLine = Barrage.make("A", "a",1,List.of(0),false,SCROLL);
        var longLine = Barrage.make("A","一".repeat(50),1,List.of(0),false,SCROLL);
        var f = Tracks.place(longLine,original(Region.TOP.band(new Profile()),true),List.of());
        var g = Tracks.place(shortLine,original(Region.TOP.band(new Profile()),false),List.of(f));
        assertNotNull(g);
        assertTrue(Math.abs(f.y()-g.y()) >= f.halfHeight+g.halfHeight);
        assertTrue(f.halfWidth > g.halfWidth);
        assertTrue(f.line.pixels() > longLine.plain().pixels());
        var big = Barrage.make("A","大",2,List.of(0),false,ZOOM);
        var h = Tracks.place(big,original(Region.TOP.band(new Profile()),false),List.of());
        assertNull(Tracks.place(big,original(Region.TOP.band(new Profile()),false),List.of(h)));
        h.distance = h.halfWidth * 2 + .2;
        assertNotNull(Tracks.place(big,original(Region.TOP.band(new Profile()),false),List.of(h)));
    }

    @Test void priorityAndCustomBounds() {
        var p = new Profile();
        p.upper = 150;
        p.lower = -50;
        var b = Barrage.make("A","hello",1,List.of(0),false,SCROLL);
        var top = Region.TOP.band(p);
        var bottom = Region.BOTTOM.band(p);
        var middle = Region.MIDDLE.band(p);
        assertEquals(1.0, top.bottom(), 1e-9);
        assertEquals(0, bottom.top(), 1e-9);
        assertEquals(.9, middle.top(), 1e-9);
        assertEquals(.1, middle.bottom(), 1e-9);
        assertEquals(1.45, Tracks.place(b,original(top,false),List.of()).y(), 1e-9);
        assertEquals(.50, Tracks.place(b,original(middle,false),List.of()).y(), 1e-9);
        assertEquals(-.45, Tracks.place(b,original(bottom,false),List.of()).y(), 1e-9);
        for (var anchor : Region.Anchor.values()) {
            p.anchor = anchor;
            var band = Region.CUSTOM.band(p);
            assertEquals(1.3, band.top(), 1e-9);
            assertEquals(.5, band.bottom(), 1e-9);
            var f = Tracks.place(b,original(band,false),List.of());
            double y = switch (anchor) { case TOP -> 1.25; case CENTER -> .9; case BOTTOM -> .55; };
            assertEquals(y, f.y(), 1e-9);
            f.distance = 2;
            var other = Tracks.place(b,original(band,false),List.of(f));
            assertNotEquals(y, other.y(), 1e-9);
            assertEquals(y, Tracks.place(b,original(band,false),List.of(other)).y(), 1e-9);
        }
    }

    @Test void onePercentFitsEvenWithEffects() {
        var p = new Profile();
        p.start = 99;
        p.end = 100;
        var band = Region.CUSTOM.band(p);
        for (var motion : Barrage.Motion.values()) {
            var f = Tracks.place(Barrage.make("B","large",2,List.of(0),false,motion),original(band,false),List.of());
            while (!f.done()) {
                var box = f.at();
                assertTrue(box.y() + .05 * box.scale() <= band.top() + 1e-9);
                assertTrue(box.y() - .05 * box.scale() >= band.bottom() - 1e-9);
                f.distance += .1;
            }
        }
    }

    @Test void legacyProfileAndInvalidBoundaries() throws Exception {
        var data = new org.bukkit.configuration.file.YamlConfiguration();
        data.loadFromString("region: BOTTOM\ncolor: '#AA00FF'\nspeed: 2.2\nchat: true\n");
        Profile p = Profile.read(data);
        assertTrue(p.chat);
        assertEquals(Region.BOTTOM, p.region);
        assertEquals(2.2, p.speed);
        assertEquals(Profile.SizeMode.ORIGINAL, p.sizeMode);
        assertEquals(0xAA00FF, p.color);
        assertEquals(94, p.upper);
        assertEquals(-94, p.lower);
        data.set("lower-y", 94);
        assertThrows(IllegalArgumentException.class, () -> Profile.read(data));
        data.set("lower-y", -94);
        data.set("custom-start", 60);
        assertThrows(IllegalArgumentException.class, () -> Profile.read(data));
    }

    @Test void atomicProfilesAndReconnect() throws Exception {
        UUID id = UUID.randomUUID();
        try (var store = new Profiles(folder,Logger.getAnonymousLogger())) {
            Profile p = new Profile();
            p.speed = 2.25;
            p.setViewingSize(Profile.SizeMode.MULTIPLY,"0.6");
            p.setViewingSize(Profile.SizeMode.FIXED,"0.12");
            p.upper = 177;
            p.lower = -141;
            p.region = Region.CUSTOM;
            p.anchor = Region.Anchor.BOTTOM;
            p.start = 12;
            p.end = 76;
            p.chat = p.gradient = p.names = p.reverse = true;
            p.enabled = false;
            p.stops.add(0x765432);
            store.save(id,p);
            p.speed = 1;
            assertEquals(2.25, store.load(id,new Profile()).speed);
        }
        try (var store = new Profiles(folder,Logger.getAnonymousLogger())) {
            Profile p = store.load(id,new Profile());
            assertTrue(p.reverse && p.names && p.chat && p.gradient && !p.enabled);
            assertEquals(0x765432,p.stops.getLast());
            assertEquals(Profile.SizeMode.FIXED, p.sizeMode);
            assertEquals(.6, p.multiplier);
            assertEquals(.12, p.fixedSize);
            assertEquals(177,p.upper);
            assertEquals(-141,p.lower);
            assertEquals(12,p.start);
            assertEquals(76,p.end);
            assertEquals(Region.Anchor.BOTTOM,p.anchor);
            assertEquals(Region.CUSTOM,p.region);
            assertFalse(store.load(UUID.randomUUID(),new Profile()).names);
        }
    }

    @Test void configCommitAndFailure() throws Exception {
        Path path = folder.resolve("config.yml");
        try (var stream = getClass().getResourceAsStream("/config.yml")) { Files.copy(stream,path); }
        Rules r = Rules.load(path);
        assertEquals(3,r.cooldown());
        assertEquals(50,r.length());
        assertTrue(r.defaults().enabled);
        assertFalse(r.defaults().chat || r.defaults().names);
        r.change(path,"cooldown","5").change(path,"maxlength","100");
        assertEquals(5, Rules.load(path).cooldown());
        assertThrows(IllegalArgumentException.class, () -> r.change(path,"maxlength","-1"));
        assertEquals(100,Rules.load(path).length());
        String valid = Files.readString(path);
        for (String broken : List.of("size: NaN", "speed: 0", "region: SKY", "chat: 'maybe'", "color: '#FFFF'")) {
            Files.writeString(path, valid.replaceFirst("(?m)^  " + broken.split(":")[0] + ":.*", "  " + broken));
            assertThrows(IllegalArgumentException.class, () -> Rules.load(path), broken);
        }
        for (String s : List.of("NaN","Infinity","0","-1","100"))
            assertThrows(IllegalArgumentException.class, () -> Profile.number(s,.25,3));
    }
}
