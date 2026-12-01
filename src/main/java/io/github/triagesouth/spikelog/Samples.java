package io.github.triagesouth.spikelog;

import java.util.ArrayList;
import java.util.List;

/**
 * Holds the stack samples of the tick that's running right now. The server thread starts and ends ticks,
 * the sampler thread adds samples, so everything in here is synchronized.
 */
public final class Samples {
	public record Sample(long atNanos, StackTraceElement[] stack) {}

	public record Tick(long number, long startNanos, long endNanos, List<Sample> samples) {
		public double millis() {
			return (endNanos - startNanos) / 1e6;
		}
	}

	private final int max;
	private long number = -1;
	private long start;
	private List<Sample> current = new ArrayList<>();

	public Samples(int maxPerTick) {
		this.max = maxPerTick;
	}

	public synchronized void start(long tick, long nanos) {
		number = tick;
		start = nanos;
		current = new ArrayList<>();
	}

	/** @return the finished tick with its samples, the buffer is empty afterwards */
	public synchronized Tick end(long nanos) {
		Tick t = new Tick(number, start, nanos, current);
		number = -1;
		current = new ArrayList<>();
		return t;
	}

	/** what the sampler thread needs to know: which tick runs and since when. -1 if none */
	public synchronized long runningTick() {
		return number;
	}

	public synchronized long runningSince() {
		return start;
	}

	/** adds a sample if {@code tick} is still the one running, so a late sample never ends up in the next tick */
	public synchronized boolean add(long tick, long nanos, StackTraceElement[] stack) {
		if (tick != number || current.size() >= max) return false;
		current.add(new Sample(nanos, stack));
		return true;
	}

	/** copy of what we have so far, for a server that's frozen and never ends the tick */
	public synchronized Tick snapshot(long nanos) {
		return new Tick(number, start, nanos, List.copyOf(current));
	}
}
