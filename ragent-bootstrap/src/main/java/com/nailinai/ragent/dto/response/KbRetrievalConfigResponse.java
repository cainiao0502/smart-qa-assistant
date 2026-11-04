package com.nailinai.ragent.dto.response;

import com.nailinai.ragent.chat.retrieve.EffectiveRetrievalConfig;
import com.nailinai.ragent.chat.retrieve.RetrievalGlobalSettings;
import com.nailinai.ragent.entity.KbRetrievalConfig;
import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class KbRetrievalConfigResponse {

    private Long kbId;
    /** null = 没有任何 KB 级覆盖。 */
    private KbRetrievalConfig overrides;
    private EffectiveRetrievalConfig effective;
    private RetrievalGlobalSettings global;
}