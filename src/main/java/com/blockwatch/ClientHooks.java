package com.blockwatch;

import java.util.function.Consumer;
import net.minecraft.core.BlockPos;

/** Lets common code ask the client to open screens without loading client classes on a server. */
public final class ClientHooks {
	@FunctionalInterface
	public interface ViewOpener {
		void open(BlockPos screenPos, int slot);
	}

	private static Consumer<BlockPos> cameraSettingsOpener = pos -> {
	};

	private static ViewOpener cameraViewOpener = (pos, slot) -> {
	};

	private static Consumer<BlockPos> consoleOpener = pos -> {
	};

	private ClientHooks() {
	}

	public static void setCameraSettingsOpener(Consumer<BlockPos> opener) {
		cameraSettingsOpener = opener;
	}

	public static void setCameraViewOpener(ViewOpener opener) {
		cameraViewOpener = opener;
	}

	/**
	 * Opens a full-screen view of a camera linked to the screen at this position, if any.
	 * The slot is the quarter that was clicked (0 top left, 1 top right, 2 bottom left, 3 bottom right).
	 */
	public static void openCameraView(BlockPos screenPos, int slot) {
		cameraViewOpener.open(screenPos, slot);
	}

	/** Client: whether the local player is holding something that works on blast shields (a linker or a shield). */
	private static java.util.function.BooleanSupplier shieldToolHeld = () -> true;

	public static void setShieldToolHeld(java.util.function.BooleanSupplier supplier) {
		shieldToolHeld = supplier;
	}

	public static boolean shieldToolHeld() {
		return shieldToolHeld.getAsBoolean();
	}

	private static Consumer<BlockPos> jammerOpener = pos -> {
	};

	public static void setJammerOpener(Consumer<BlockPos> opener) {
		jammerOpener = opener;
	}

	public static void openJammer(BlockPos pos) {
		jammerOpener.accept(pos);
	}

	public static void setConsoleOpener(Consumer<BlockPos> opener) {
		consoleOpener = opener;
	}

	public static void openConsole(BlockPos pos) {
		consoleOpener.accept(pos);
	}

	public static void openCameraSettings(BlockPos pos) {
		cameraSettingsOpener.accept(pos);
	}
}
