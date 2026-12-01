package com.example.slowmod;

/** pretends to be a badly written mod that blocks the thread for a while */
public final class SlowThing {
	private SlowThing() {}

	public static long burn(long millis) {
		long end = System.nanoTime() + millis * 1_000_000L;
		long x = 0;
		while (System.nanoTime() < end) x += Long.numberOfTrailingZeros(x + System.nanoTime());
		return x;
	}
}
