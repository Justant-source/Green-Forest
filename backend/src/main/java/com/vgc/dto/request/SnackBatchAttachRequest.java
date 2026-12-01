package com.vgc.dto.request;

import java.util.List;

public class SnackBatchAttachRequest {
    private List<Long> requestIds;

    public List<Long> getRequestIds() { return requestIds; }
    public void setRequestIds(List<Long> requestIds) { this.requestIds = requestIds; }
}
