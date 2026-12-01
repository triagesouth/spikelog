package io.github.triagesouth.spikelog;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Guesses what the server was busy with from one stack sample. Goes from the top of the stack
 * (the method that was actually running) down and takes the first thing it recognizes.
 */
public final class Classifier {
	private record Rule(String contains, String label) {}

	// order matters a bit: more specific things first
	private static final List<Rule> RULES = List.of(
		new Rule("RegionFile", "saving chunks"),
		new Rule("IOWorker", "saving chunks"),
		new Rule("ChunkMap.save", "saving chunks"),
		new Rule("ChunkSerializer", "saving chunks"),
		new Rule("SerializableChunkData", "saving chunks"),
		new Rule("NoiseBasedChunkGenerator", "generating chunks"),
		new Rule("ChunkGenerator", "generating chunks"),
		new Rule("WorldGenRegion", "generating chunks"),
		new Rule("levelgen", "generating chunks"),
		new Rule("pathfinder", "mob pathfinding"),
		new Rule("PathNavigation", "mob pathfinding"),
		new Rule("HopperBlockEntity", "hoppers"),
		new Rule("RedStoneWireBlock", "redstone"),
		new Rule("redstone", "redstone"),
		new Rule("PistonBaseBlock", "redstone"),
		new Rule("DiodeBlock", "redstone"),
		new Rule("lighting", "lighting"),
		new Rule("LightEngine", "lighting"),
		new Rule("ServerChunkCache", "loading chunks"),
		new Rule("DistanceManager", "loading chunks"),
		new Rule("ChunkHolder", "loading chunks"),
		new Rule("Commands.performCommand", "commands"),
		new Rule("brigadier", "commands"),
		new Rule("ServerGamePacketListenerImpl", "player actions"),
		new Rule("BoundTickingBlockEntity", "block entities"),
		new Rule("world.entity.ai", "mob AI"),
		new Rule("tickNonPassenger", "entities"),
		new Rule("EntityTickList", "entities"),
		new Rule("tickBlock", "block ticks"),
		new Rule("tickChunk", "random ticks"),
		new Rule("saveAllChunks", "autosave"),
		new Rule("saveEverything", "autosave")
	);

	// fabric mixin handler methods look like handler$zbc000$modid$name, so we can tell which mod it was
	private static final Pattern MIXIN = Pattern.compile("^(?:handler|redirect|modify|wrapOperation|wrapWithCondition|localvar)\\$[a-z0-9]+\\$([a-z0-9_-]+)\\$");

	private static final List<String> NOT_MODS = List.of(
		"java.", "javax.", "jdk.", "sun.", "com.sun.", "net.minecraft.", "com.mojang.", "it.unimi.", "io.netty.",
		"org.spongepowered.", "net.fabricmc.", "org.slf4j.", "org.apache.", "com.google.", "io.github.triagesouth.spikelog."
	);

	private Classifier() {}

	public static String classify(StackTraceElement[] stack) {
		for (StackTraceElement f : stack) {
			String mod = modOf(f);
			if (mod != null) return "mod: " + mod;
			String full = f.getClassName() + "." + f.getMethodName();
			for (Rule r : RULES) {
				if (full.contains(r.contains())) return r.label();
			}
		}
		if (stack.length > 0 && isWaiting(stack[0])) return "waiting (sleep or lock)";
		return "other";
	}

	/** the mod a frame belongs to, if it's not minecraft or a library */
	static String modOf(StackTraceElement f) {
		Matcher m = MIXIN.matcher(f.getMethodName());
		if (m.find()) return m.group(1);
		String cls = f.getClassName();
		for (String p : NOT_MODS) {
			if (cls.startsWith(p)) return null;
		}
		// show the package, that's usually enough to tell the mod
		int dot = cls.lastIndexOf('.');
		return dot > 0 ? cls.substring(0, dot) : cls;
	}

	private static boolean isWaiting(StackTraceElement f) {
		String m = f.getMethodName();
		return m.equals("park") || m.equals("sleep") || m.equals("sleep0") || m.equals("wait") || m.equals("wait0");
	}
}
