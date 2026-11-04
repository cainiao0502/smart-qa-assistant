package com.nailinai.ragent.chat.service;

import com.nailinai.ragent.dto.request.CreateKnowledgeBaseRequest;
import com.nailinai.ragent.dto.request.ShareKnowledgeBaseRequest;
import com.nailinai.ragent.dto.response.KbMemberResponse;
import com.nailinai.ragent.dto.response.KnowledgeBaseResponse;

import java.util.List;

public interface KnowledgeBaseService {

    KnowledgeBaseResponse create(CreateKnowledgeBaseRequest request);

    List<KnowledgeBaseResponse> list();

    void delete(Long kbId);

    /** 成员列表（owner 排在最前），读权限即可查看。 */
    List<KbMemberResponse> listMembers(Long kbId);

    /** 分享/改角色（仅 owner）。 */
    KbMemberResponse addMember(Long kbId, ShareKnowledgeBaseRequest request);

    /** 移除成员（仅 owner）。 */
    void removeMember(Long kbId, Long userId);
}
