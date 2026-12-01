package io.github.triagesouth.spikelog;

import net.fabricmc.api.DedicatedServerModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.locks.LockSupport;

public class SpikeLog implements DedicatedServerModInitializer {
	static final Logger LOG = LoggerFactory.getLogger("spikelog");

	private final Path configFile = FabricLoader.getInstance().getConfigDir().resolve("spikelog.json");
	private final ReportFiles files = new ReportFiles(FabricLoader.getInstance().getGameDir().resolve("logs").resolve("spikes"));
	private final Deque<String> recent = new ArrayDeque<>();

	private volatile Config config = new Config();
	private Samples samples = new Samples(5000);
	private volatile boolean running;
	private Thread sampler;
	private ExecutorService writer;
	private long tick;
	private long startedAt;
	private long lastTold;

	@Override
	public void onInitializeServer() {
		reload();
		ServerLifecycleEvents.SERVER_STARTED.register(this::start);
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> stop());
		ServerTickEvents.START_SERVER_TICK.register(server -> samples.start(++tick, System.nanoTime()));
		ServerTickEvents.END_SERVER_TICK.register(this::endTick);

		CommandRegistrationCallback.EVENT.register((dispatcher, registry, env) -> dispatcher.register(
			Commands.literal("spikes")
				.requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
				.executes(ctx -> {
					List<String> list;
					synchronized (recent) {
						list = new ArrayList<>(recent);
					}
					if (list.isEmpty()) {
						ctx.getSource().sendSuccess(() -> Component.literal("no lag spikes since the server started"), false);
					} else {
						ctx.getSource().sendSuccess(() -> Component.literal("last lag spikes, newest first (reports are in logs/spikes):"), false);
						for (String s : list) ctx.getSource().sendSuccess(() -> Component.literal(s).withStyle(ChatFormatting.GRAY), false);
					}
					return list.size();
				})
				.then(Commands.literal("reload").executes(ctx -> {
					String err = reload();
					if (err != null) {
						ctx.getSource().sendFailure(Component.literal("kept the old config: " + err));
						return 0;
					}
					ctx.getSource().sendSuccess(() -> Component.literal("spikelog config reloaded"), true);
					return 1;
				}))));
	}

	private String reload() {
		try {
			config = Config.load(configFile);
			return null;
		} catch (Exception e) {
			LOG.error("can't load {}: {}", configFile, e.getMessage());
			return e.getMessage();
		}
	}

	private void start(MinecraftServer server) {
		startedAt = System.nanoTime();
		writer = Executors.newSingleThreadExecutor(r -> {
			Thread t = new Thread(r, "spikelog writer");
			t.setDaemon(true);
			return t;
		});
		running = true;
		Thread serverThread = server.getRunningThread();
		sampler = new Thread(() -> sampleLoop(serverThread), "spikelog sampler");
		sampler.setDaemon(true);
		sampler.start();
	}

	private void stop() {
		running = false;
		if (sampler != null) sampler.interrupt();
		if (writer != null) writer.shutdown();
	}

	private void sampleLoop(Thread serverThread) {
		long frozenReported = -1;
		while (running) {
			Config c = config;
			LockSupport.parkNanos(c.sampleEveryMs * 1_000_000L);
			long t = samples.runningTick();
			if (t < 0 || inStartup()) continue;
			long now = System.nanoTime();
			long elapsed = now - samples.runningSince();
			if (elapsed < c.sampleAfterMs * 1_000_000L) continue;

			samples.add(t, now, serverThread.getStackTrace());

			if (elapsed > c.frozenAfterSeconds * 1_000_000_000L && frozenReported != t) {
				// the tick isn't over yet and might never be, so write what we have now
				frozenReported = t;
				Report r = new Report(samples.snapshot(now), LocalDateTime.now(), true);
				LOG.warn("{}", r.summary());
				save(r);
			}
		}
	}

	private boolean inStartup() {
		return System.nanoTime() - startedAt < config.ignoreFirstSeconds * 1_000_000_000L;
	}

	private void endTick(MinecraftServer server) {
		Samples.Tick t = samples.end(System.nanoTime());
		if (startedAt == 0 || inStartup() || t.millis() < config.limitMs) return;

		Report r = new Report(t, LocalDateTime.now(), false);
		String summary = r.summary();
		LOG.warn("lag spike: {}", summary);
		synchronized (recent) {
			recent.addFirst(LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss")) + " " + summary);
			while (recent.size() > 10) recent.removeLast();
		}
		save(r);
		tellOps(server, summary);
	}

	private void save(Report r) {
		Config c = config;
		ExecutorService w = writer;
		if (w == null || w.isShutdown()) return;
		// building the text and writing the file happens off the server thread
		w.execute(() -> {
			try {
				files.write(r.fileName(), r.text(c.limitMs), c.keepReports);
			} catch (Exception e) {
				LOG.error("couldn't write spike report: {}", e.toString());
			}
		});
	}

	private void tellOps(MinecraftServer server, String summary) {
		Config c = config;
		long now = System.nanoTime();
		if (!c.tellOps || now - lastTold < c.tellOpsCooldownSeconds * 1_000_000_000L) return;
		lastTold = now;
		Component msg = Component.literal("[spikelog] " + summary).withStyle(ChatFormatting.YELLOW);
		for (ServerPlayer p : server.getPlayerList().getPlayers()) {
			if (Commands.hasPermission(Commands.LEVEL_GAMEMASTERS).test(p.createCommandSourceStack())) p.sendSystemMessage(msg);
		}
	}
}
