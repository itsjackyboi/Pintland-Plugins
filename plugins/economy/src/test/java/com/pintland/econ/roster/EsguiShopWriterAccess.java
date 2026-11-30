package com.pintland.econ.roster;

import com.pintland.econ.prosperity.ProsperitySettings.Band;

/** Test access to the package-private renderer from other test packages. */
public final class EsguiShopWriterAccess {

    private EsguiShopWriterAccess() {
    }

    public static String render(RosterShop shop, Band band) {
        return EsguiShopWriter.renderShop(shop, m -> 1.0, band);
    }

    public static String render(RosterShop shop, java.util.function.Function<String, Double> factor, Band band) {
        return EsguiShopWriter.renderShop(shop, factor, band);
    }
}
