package io.github.triagesouth.spikelog;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** config/spikelog.json */
public final class Config {
	/** a tick slower than this gets a report */
	public int limitMs = 150;
	/** sampling starts this far into a tick. normal ticks are faster, so they cost nothing */
	public int sampleAfterMs = 30;
	public int sampleEveryMs = 4;
	/** if one tick runs this long, write a report right away instead of waiting for it to end */
	public int frozenAfterSeconds = 10;
	/** the first ticks after starting are always slow, skip them */
	public int ignoreFirstSeconds = 60;
	public int keepReports = 100;
	/** tell ops in chat when a spike happens */
	public boolean tellOps = true;
	public int tellOpsCooldownSeconds = 60;

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	public static Config load(Path file) throws IOException {
		if (!Files.exists(file)) {
			Config c = new Config();
			Files.createDirectories(file.toAbsolutePath().getParent());
			Files.writeString(file, GSON.toJson(c) + "\n");
			return c;
		}
		Config c;
		try {
			c = GSON.fromJson(Files.readString(file), Config.class);
		} catch (JsonParseException e) {
			Throwable cause = e.getCause() != null ? e.getCause() : e;
			throw new IOException(file.getFileName() + " is not valid json: " + cause.getMessage());
		}
		if (c == null) c = new Config();
		c.fix();
		return c;
	}

	void fix() {
		limitMs = Math.max(limitMs, 55);
		sampleEveryMs = Math.clamp(sampleEveryMs, 1, 100);
		// sampling has to start before the limit or there's nothing to show
		sampleAfterMs = Math.clamp(sampleAfterMs, 0, limitMs - 5);
		frozenAfterSeconds = Math.max(frozenAfterSeconds, 2);
		ignoreFirstSeconds = Math.max(ignoreFirstSeconds, 0);
		keepReports = Math.max(keepReports, 1);
		tellOpsCooldownSeconds = Math.max(tellOpsCooldownSeconds, 0);
	}
}
