package com.bocha.amalgam;

import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

/** Amalgam Lib as a mod: sets up the amalgam (see {@link Amalgam}). */
@Mod(Amalgam.NAMESPACE)
public class AmalgamLibMod {
	public AmalgamLibMod(FMLJavaModLoadingContext context) {
		Amalgam.register(context.getModEventBus());
	}
}
