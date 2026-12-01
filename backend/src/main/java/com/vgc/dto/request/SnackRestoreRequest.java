package com.vgc.dto.request;

public class SnackRestoreRequest {
    /** PENDING | PURCHASED */
    private String target;
    private String memo;

    public String getTarget() { return target; }
    public void setTarget(String target) { this.target = target; }
    public String getMemo() { return memo; }
    public void setMemo(String memo) { this.memo = memo; }
}
