package io.github.triagesouth.spikelog;

import com.example.slowmod.SlowThing;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.*;

class ReportTest {
	static final LocalDateTime WHEN = LocalDateTime.of(2026, 12, 1, 14, 3, 22);

	static StackTraceElement f(String cls, String method) {
		return ClassifierTest.f(cls, method);
	}

	static Samples.Tick tick(long ms, StackTraceElement[]... stacks) {
		List<Samples.Sample> list = new ArrayList<>();
		for (int i = 0; i < stacks.length; i++) list.add(new Samples.Sample(30_000_000L + i * 4_000_000L, stacks[i]));
		return new Samples.Tick(7, 0, ms * 1_000_000L, list);
	}

	final StackTraceElement[] saving = { f("net.minecraft.world.level.chunk.storage.RegionFile", "write"), f("net.minecraft.server.MinecraftServer", "tickServer") };
	final StackTraceElement[] path = { f("net.minecraft.world.level.pathfinder.PathFinder", "findPath"), f("net.minecraft.server.MinecraftServer", "tickServer") };

	@Test
	void causesAndSummary() {
		Report r = new Report(tick(830, saving, saving, saving, path), WHEN, false);
		assertEquals("saving chunks", r.causes().get(0).name());
		assertEquals(75.0, r.causes().get(0).percent(), 0.001);
		assertEquals("tick 7 took 830 ms, mostly saving chunks (75%)", r.summary());
		assertEquals("2026-12-01_14-03-22_830ms.txt", r.fileName());
	}

	@Test
	void hotMethodsSkipTheOnesInEverySample() {
		Report r = new Report(tick(200, saving, saving, path), WHEN, false);
		List<Report.Share> hot = r.hotMethods(10);
		assertEquals("net.minecraft.world.level.chunk.storage.RegionFile.write", hot.get(0).name());
		assertTrue(hot.stream().noneMatch(s -> s.name().endsWith("tickServer")));
	}

	@Test
	void recursionCountsOnce() {
		StackTraceElement[] deep = { f("a.B", "walk"), f("a.B", "walk"), f("a.B", "walk"), f("x.Y", "root") };
		StackTraceElement[] other = { f("c.D", "x"), f("x.Y", "root") };
		Report r = new Report(tick(200, deep, other), WHEN, false);
		assertEquals(1, r.hotMethods(5).stream().filter(s -> s.name().equals("a.B.walk")).findFirst().orElseThrow().count());
	}

	@Test
	void noSamples() {
		Report r = new Report(tick(160), WHEN, false);
		assertTrue(r.summary().contains("no samples"));
		assertTrue(r.text(150).contains("0 samples"));
	}

	@Test
	void frozenText() {
		Report r = new Report(tick(12_500, saving), WHEN, true);
		assertEquals("tick 7 has been running for 12.5 s, mostly saving chunks (100%)", r.summary());
		assertTrue(r.fileName().endsWith("_frozen.txt"));
		assertTrue(r.text(150).contains("might be stuck"));
	}

	@Test
	void fullText() {
		String text = new Report(tick(830, saving, path), WHEN, false).text(150);
		assertTrue(text.startsWith("spikelog report, 2026-12-01 14:03:22\n"));
		assertTrue(text.contains("limit is 150 ms, 2 samples taken from 30 ms into the tick on"));
		assertTrue(text.contains("   50.0%  mob pathfinding"));
		assertTrue(text.contains("  at net.minecraft.world.level.chunk.storage.RegionFile.write(Unknown Source)"));
	}

	@Test
	void samplesFromAnotherTickAreDropped() {
		Samples s = new Samples(10);
		s.start(1, 0);
		assertTrue(s.add(1, 5, saving));
		Samples.Tick t = s.end(100);
		assertFalse(s.add(1, 105, saving), "tick 1 is over");
		s.start(2, 110);
		assertEquals(1, t.samples().size());
		assertEquals(0, s.end(120).samples().size());
	}

	@Test
	void maxSamplesPerTick() {
		Samples s = new Samples(2);
		s.start(1, 0);
		s.add(1, 1, saving);
		s.add(1, 2, saving);
		assertFalse(s.add(1, 3, saving));
	}

	/** the real thing: sample a thread that's stuck in "mod" code, like the sampler does with the server thread */
	@Test
	void samplingARealThreadFindsTheSlowMod() throws Exception {
		Samples samples = new Samples(1000);
		CountDownLatch started = new CountDownLatch(1);
		Thread server = new Thread(() -> {
			samples.start(1, System.nanoTime());
			started.countDown();
			SlowThing.burn(300);
		});
		server.start();
		started.await();
		while (server.isAlive()) {
			samples.add(1, System.nanoTime(), server.getStackTrace());
			Thread.sleep(4);
		}
		Samples.Tick t = samples.end(System.nanoTime());
		assertTrue(t.samples().size() > 20, "got " + t.samples().size() + " samples");

		Report r = new Report(t, WHEN, false);
		Report.Share top = r.causes().get(0);
		assertEquals("mod: com.example.slowmod", top.name());
		assertTrue(top.percent() > 80, r.text(150));
	}

	@Test
	void oldReportsGetDeleted(@TempDir Path dir) throws IOException {
		ReportFiles files = new ReportFiles(dir.resolve("spikes"));
		for (int i = 1; i <= 5; i++) files.write("2026-12-01_10-00-0" + i + "_200ms.txt", "x", 3);
		List<Path> left = files.list();
		assertEquals(3, left.size());
		assertEquals("2026-12-01_10-00-03_200ms.txt", left.get(0).getFileName().toString());
		assertTrue(Files.exists(dir.resolve("spikes/2026-12-01_10-00-05_200ms.txt")));
	}

	@Test
	void configFixesBadValues(@TempDir Path dir) throws IOException {
		Path file = dir.resolve("spikelog.json");
		Files.writeString(file, "{ \"limitMs\": 10, \"sampleAfterMs\": 500, \"sampleEveryMs\": 0 }");
		Config c = Config.load(file);
		assertEquals(55, c.limitMs);
		assertEquals(50, c.sampleAfterMs);
		assertEquals(1, c.sampleEveryMs);
		Config fresh = Config.load(dir.resolve("new/spikelog.json"));
		assertEquals(150, fresh.limitMs);
	}
}
