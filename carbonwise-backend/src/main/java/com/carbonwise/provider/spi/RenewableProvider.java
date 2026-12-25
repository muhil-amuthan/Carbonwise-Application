package com.carbonwise.provider.spi;

import com.carbonwise.provider.dto.ProviderDTO;

public interface RenewableProvider {
    String providerKey();
    String displayName();
    boolean supportsRegion(String region);
    boolean isConfigured();
    ProviderDTO.RenewableSnapshotDTO fetchCurrentRenewable(String region, Double latitude, Double longitude);
}
