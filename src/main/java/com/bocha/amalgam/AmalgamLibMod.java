package com.bocha.amalgam;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;

/** Amalgam Lib as a mod: sets up the amalgam (see {@link Amalgam}). */
@Mod(Amalgam.NAMESPACE)
public class AmalgamLibMod {
	public AmalgamLibMod(IEventBus modEventBus) {
		Amalgam.register(modEventBus);
	}
}
