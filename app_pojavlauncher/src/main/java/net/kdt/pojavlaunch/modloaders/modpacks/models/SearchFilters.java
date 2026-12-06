package net.kdt.pojavlaunch.modloaders.modpacks.models;

import org.jetbrains.annotations.Nullable;

/**
 * Search filters, passed to APIs
 */
public class SearchFilters {
    public boolean isModpack;
    public String name;
    @Nullable public String mcVersion;
    @Nullable public String modloader; // fabric, forge, quilt, neoforge (null = any)
    /** One of Constants.SOURCE_*; Constants.SOURCE_ANY (the default) searches every source */
    public int source = Constants.SOURCE_ANY;

    /**
     * Snapshot of these filters for a single search request. The fragment keeps
     * mutating one shared instance for the next search, so an in-flight search
     * must work on its own copy instead of reading values that change under it.
     */
    public SearchFilters copy() {
        SearchFilters copy = new SearchFilters();
        copy.isModpack = isModpack;
        copy.name = name;
        copy.mcVersion = mcVersion;
        copy.modloader = modloader;
        copy.source = source;
        return copy;
    }
}
