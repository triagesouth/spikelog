package io.github.triagesouth.spikelog;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ClassifierTest {
	static StackTraceElement f(String cls, String method) {
		return new StackTraceElement(cls, method, null, -1);
	}

	@Test
	void chunkSaving() {
		StackTraceElement[] s = {
			f("java.io.RandomAccessFile", "writeBytes"),
			f("net.minecraft.world.level.chunk.storage.RegionFile", "write"),
			f("net.minecraft.server.MinecraftServer", "tickServer"),
		};
		assertEquals("saving chunks", Classifier.classify(s));
	}

	@Test
	void topOfStackWins() {
		// pathfinding called from entity ticking counts as pathfinding
		StackTraceElement[] s = {
			f("net.minecraft.world.level.pathfinder.PathFinder", "findPath"),
			f("net.minecraft.server.level.ServerLevel", "tickNonPassenger"),
		};
		assertEquals("mob pathfinding", Classifier.classify(s));
	}

	@Test
	void modPackage() {
		StackTraceElement[] s = {
			f("java.util.HashMap", "get"),
			f("com.someone.coolmod.Thing", "onTick"),
			f("net.minecraft.server.MinecraftServer", "tickServer"),
		};
		assertEquals("mod: com.someone.coolmod", Classifier.classify(s));
	}

	@Test
	void modMixinHandlerGivesModId() {
		StackTraceElement[] s = {
			f("net.minecraft.world.entity.Entity", "handler$zbc000$fancymod$onTick"),
			f("net.minecraft.world.entity.Entity", "tick"),
		};
		assertEquals("mod: fancymod", Classifier.classify(s));
	}

	@Test
	void librariesAreNotMods() {
		assertNull(Classifier.modOf(f("it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap", "get")));
		assertNull(Classifier.modOf(f("org.spongepowered.asm.mixin.Mixins", "x")));
	}

	@Test
	void waitingAndOther() {
		assertEquals("waiting (sleep or lock)", Classifier.classify(new StackTraceElement[] { f("jdk.internal.misc.Unsafe", "park") }));
		assertEquals("other", Classifier.classify(new StackTraceElement[] { f("net.minecraft.Util", "nothing") }));
		assertEquals("other", Classifier.classify(new StackTraceElement[0]));
	}
}
