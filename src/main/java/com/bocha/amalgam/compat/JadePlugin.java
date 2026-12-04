package com.bocha.amalgam.compat;

import snownee.jade.api.IWailaCommonRegistration;
import snownee.jade.api.IWailaPlugin;
import snownee.jade.api.WailaPlugin;

import com.bocha.amalgam.Amalgam;

/**
 * Soft compat with Jade: found and loaded by Jade itself, so it's never touched without Jade installed.
 * <p>
 * Jade normally names a block after the block. For an amalgam it uses the picked item instead, the piece the cursor is
 * on (see AmalgamBlock#getCloneItemStack), so the tooltip names that one.
 */
@WailaPlugin
public class JadePlugin implements IWailaPlugin {
	@Override
	public void register(IWailaCommonRegistration registration) {
		registration.blockOperations().pick(Amalgam.BLOCK.getKey());
	}
}
