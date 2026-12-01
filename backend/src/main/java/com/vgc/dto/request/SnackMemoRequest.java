package com.vgc.dto.request;

public class SnackMemoRequest {
    private String memo;
    /** null 이면 true. */
    private Boolean notify;

    public String getMemo() { return memo; }
    public void setMemo(String memo) { this.memo = memo; }
    public Boolean getNotify() { return notify; }
    public void setNotify(Boolean notify) { this.notify = notify; }
}
