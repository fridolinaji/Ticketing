package id.mdd.mifare_mdd_lib.model;

import com.google.gson.annotations.SerializedName;
import com.sunmi.scan.Config;
import kotlin.Metadata;
import kotlin.jvm.internal.DefaultConstructorMarker;
import kotlin.jvm.internal.Intrinsics;
import kotlinx.coroutines.scheduling.WorkQueueKt;

@Metadata(d1 = {"\u0000\"\n\u0002\u0018\u0002\n\u0002\u0010\u0000\n\u0000\n\u0002\u0010\u000e\n\u0002\b0\n\u0002\u0010\u000b\n\u0002\b\u0002\n\u0002\u0010\b\n\u0002\b\u0002\b\u0087\b\u0018\u00002\u00020\u0001Bs\u0012\b\b\u0002\u0010\u0002\u001a\u00020\u0003\u0012\b\b\u0002\u0010\u0004\u001a\u00020\u0003\u0012\b\b\u0002\u0010\u0005\u001a\u00020\u0003\u0012\b\b\u0002\u0010\u0006\u001a\u00020\u0003\u0012\b\b\u0002\u0010\u0007\u001a\u00020\u0003\u0012\b\b\u0002\u0010\b\u001a\u00020\u0003\u0012\b\b\u0002\u0010\t\u001a\u00020\u0003\u0012\b\b\u0002\u0010\n\u001a\u00020\u0003\u0012\b\b\u0002\u0010\u000b\u001a\u00020\u0003\u0012\b\b\u0002\u0010\f\u001a\u00020\u0003\u0012\b\b\u0002\u0010\r\u001a\u00020\u0003¢\u0006\u0002\u0010\u000eJ\t\u0010'\u001a\u00020\u0003HÆ\u0003J\t\u0010(\u001a\u00020\u0003HÆ\u0003J\t\u0010)\u001a\u00020\u0003HÆ\u0003J\t\u0010*\u001a\u00020\u0003HÆ\u0003J\t\u0010+\u001a\u00020\u0003HÆ\u0003J\t\u0010,\u001a\u00020\u0003HÆ\u0003J\t\u0010-\u001a\u00020\u0003HÆ\u0003J\t\u0010.\u001a\u00020\u0003HÆ\u0003J\t\u0010/\u001a\u00020\u0003HÆ\u0003J\t\u00100\u001a\u00020\u0003HÆ\u0003J\t\u00101\u001a\u00020\u0003HÆ\u0003Jw\u00102\u001a\u00020\u00002\b\b\u0002\u0010\u0002\u001a\u00020\u00032\b\b\u0002\u0010\u0004\u001a\u00020\u00032\b\b\u0002\u0010\u0005\u001a\u00020\u00032\b\b\u0002\u0010\u0006\u001a\u00020\u00032\b\b\u0002\u0010\u0007\u001a\u00020\u00032\b\b\u0002\u0010\b\u001a\u00020\u00032\b\b\u0002\u0010\t\u001a\u00020\u00032\b\b\u0002\u0010\n\u001a\u00020\u00032\b\b\u0002\u0010\u000b\u001a\u00020\u00032\b\b\u0002\u0010\f\u001a\u00020\u00032\b\b\u0002\u0010\r\u001a\u00020\u0003HÆ\u0001J\u0013\u00103\u001a\u0002042\b\u00105\u001a\u0004\u0018\u00010\u0001HÖ\u0003J\t\u00106\u001a\u000207HÖ\u0001J\t\u00108\u001a\u00020\u0003HÖ\u0001R\u001e\u0010\u0007\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u000f\u0010\u0010\"\u0004\b\u0011\u0010\u0012R\u001e\u0010\u0005\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u0013\u0010\u0010\"\u0004\b\u0014\u0010\u0012R\u001e\u0010\u0006\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u0015\u0010\u0010\"\u0004\b\u0016\u0010\u0012R\u001e\u0010\f\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u0017\u0010\u0010\"\u0004\b\u0018\u0010\u0012R\u001e\u0010\n\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u0019\u0010\u0010\"\u0004\b\u001a\u0010\u0012R\u001e\u0010\u0002\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u001b\u0010\u0010\"\u0004\b\u001c\u0010\u0012R\u001e\u0010\t\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u001d\u0010\u0010\"\u0004\b\u001e\u0010\u0012R\u001e\u0010\b\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u001f\u0010\u0010\"\u0004\b \u0010\u0012R\u001e\u0010\r\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b!\u0010\u0010\"\u0004\b\"\u0010\u0012R\u001e\u0010\u000b\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b#\u0010\u0010\"\u0004\b$\u0010\u0012R\u001e\u0010\u0004\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b%\u0010\u0010\"\u0004\b&\u0010\u0012¨\u00069"}, d2 = {"Lid/mdd/mifare_mdd_lib/model/DeductPrepaidRequest;", "", "mid", "", "tid", "bid", "cardNumber", "amount", "reffNo", "prevBalance", "lastBalance", "samReport", "deviceTimestamp", "requestTimestamp", "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)V", "getAmount", "()Ljava/lang/String;", "setAmount", "(Ljava/lang/String;)V", "getBid", "setBid", "getCardNumber", "setCardNumber", "getDeviceTimestamp", "setDeviceTimestamp", "getLastBalance", "setLastBalance", "getMid", "setMid", "getPrevBalance", "setPrevBalance", "getReffNo", "setReffNo", "getRequestTimestamp", "setRequestTimestamp", "getSamReport", "setSamReport", "getTid", "setTid", "component1", "component10", "component11", "component2", "component3", "component4", "component5", "component6", "component7", "component8", "component9", "copy", "equals", "", "other", "hashCode", "", "toString", "mifare_mdd_lib_release"}, k = 1, mv = {1, 6, 0}, xi = 48)
public final class DeductPrepaidRequest {

    @SerializedName("amount")
    private String amount;

    @SerializedName("bid")
    private String bid;

    @SerializedName("card_number")
    private String cardNumber;

    @SerializedName("device_timestamp")
    private String deviceTimestamp;

    @SerializedName("last_balance")
    private String lastBalance;

    @SerializedName("mid")
    private String mid;

    @SerializedName("prev_balance")
    private String prevBalance;

    @SerializedName("reff_no")
    private String reffNo;

    @SerializedName("request_timestamp")
    private String requestTimestamp;

    @SerializedName("sam_report")
    private String samReport;

    @SerializedName("tid")
    private String tid;

    public DeductPrepaidRequest() {
        this(null, null, null, null, null, null, null, null, null, null, null, 2047, null);
    }

    public final String getMid() {
        return this.mid;
    }

    public final String getDeviceTimestamp() {
        return this.deviceTimestamp;
    }

    public final String getRequestTimestamp() {
        return this.requestTimestamp;
    }

    public final String getTid() {
        return this.tid;
    }

    public final String getBid() {
        return this.bid;
    }

    public final String getCardNumber() {
        return this.cardNumber;
    }

    public final String getAmount() {
        return this.amount;
    }

    public final String getReffNo() {
        return this.reffNo;
    }

    public final String getPrevBalance() {
        return this.prevBalance;
    }

    public final String getLastBalance() {
        return this.lastBalance;
    }

    public final String getSamReport() {
        return this.samReport;
    }

    public final DeductPrepaidRequest copy(String mid, String tid, String bid, String cardNumber, String amount, String reffNo, String prevBalance, String lastBalance, String samReport, String deviceTimestamp, String requestTimestamp) {
        Intrinsics.checkNotNullParameter(mid, "mid");
        Intrinsics.checkNotNullParameter(tid, "tid");
        Intrinsics.checkNotNullParameter(bid, "bid");
        Intrinsics.checkNotNullParameter(cardNumber, "cardNumber");
        Intrinsics.checkNotNullParameter(amount, "amount");
        Intrinsics.checkNotNullParameter(reffNo, "reffNo");
        Intrinsics.checkNotNullParameter(prevBalance, "prevBalance");
        Intrinsics.checkNotNullParameter(lastBalance, "lastBalance");
        Intrinsics.checkNotNullParameter(samReport, "samReport");
        Intrinsics.checkNotNullParameter(deviceTimestamp, "deviceTimestamp");
        Intrinsics.checkNotNullParameter(requestTimestamp, "requestTimestamp");
        return new DeductPrepaidRequest(mid, tid, bid, cardNumber, amount, reffNo, prevBalance, lastBalance, samReport, deviceTimestamp, requestTimestamp);
    }

    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof DeductPrepaidRequest)) {
            return false;
        }
        DeductPrepaidRequest deductPrepaidRequest = (DeductPrepaidRequest) other;
        return Intrinsics.areEqual(this.mid, deductPrepaidRequest.mid) && Intrinsics.areEqual(this.tid, deductPrepaidRequest.tid) && Intrinsics.areEqual(this.bid, deductPrepaidRequest.bid) && Intrinsics.areEqual(this.cardNumber, deductPrepaidRequest.cardNumber) && Intrinsics.areEqual(this.amount, deductPrepaidRequest.amount) && Intrinsics.areEqual(this.reffNo, deductPrepaidRequest.reffNo) && Intrinsics.areEqual(this.prevBalance, deductPrepaidRequest.prevBalance) && Intrinsics.areEqual(this.lastBalance, deductPrepaidRequest.lastBalance) && Intrinsics.areEqual(this.samReport, deductPrepaidRequest.samReport) && Intrinsics.areEqual(this.deviceTimestamp, deductPrepaidRequest.deviceTimestamp) && Intrinsics.areEqual(this.requestTimestamp, deductPrepaidRequest.requestTimestamp);
    }

    public int hashCode() {
        return (((((((((((((((((((this.mid.hashCode() * 31) + this.tid.hashCode()) * 31) + this.bid.hashCode()) * 31) + this.cardNumber.hashCode()) * 31) + this.amount.hashCode()) * 31) + this.reffNo.hashCode()) * 31) + this.prevBalance.hashCode()) * 31) + this.lastBalance.hashCode()) * 31) + this.samReport.hashCode()) * 31) + this.deviceTimestamp.hashCode()) * 31) + this.requestTimestamp.hashCode();
    }

    public String toString() {
        StringBuilder sb = new StringBuilder("DeductPrepaidRequest(mid=");
        sb.append(this.mid).append(", tid=").append(this.tid).append(", bid=").append(this.bid).append(", cardNumber=").append(this.cardNumber).append(", amount=").append(this.amount).append(", reffNo=").append(this.reffNo).append(", prevBalance=").append(this.prevBalance).append(", lastBalance=").append(this.lastBalance).append(", samReport=").append(this.samReport).append(", deviceTimestamp=").append(this.deviceTimestamp).append(", requestTimestamp=").append(this.requestTimestamp).append(')');
        return sb.toString();
    }

    public DeductPrepaidRequest(String str, String str2, String str3, String str4, String str5, String str6, String str7, String str8, String str9, String str10, String str11) {
        Intrinsics.checkNotNullParameter(str, "mid");
        Intrinsics.checkNotNullParameter(str2, "tid");
        Intrinsics.checkNotNullParameter(str3, "bid");
        Intrinsics.checkNotNullParameter(str4, "cardNumber");
        Intrinsics.checkNotNullParameter(str5, "amount");
        Intrinsics.checkNotNullParameter(str6, "reffNo");
        Intrinsics.checkNotNullParameter(str7, "prevBalance");
        Intrinsics.checkNotNullParameter(str8, "lastBalance");
        Intrinsics.checkNotNullParameter(str9, "samReport");
        Intrinsics.checkNotNullParameter(str10, "deviceTimestamp");
        Intrinsics.checkNotNullParameter(str11, "requestTimestamp");
        this.mid = str;
        this.tid = str2;
        this.bid = str3;
        this.cardNumber = str4;
        this.amount = str5;
        this.reffNo = str6;
        this.prevBalance = str7;
        this.lastBalance = str8;
        this.samReport = str9;
        this.deviceTimestamp = str10;
        this.requestTimestamp = str11;
    }

    public DeductPrepaidRequest(String str, String str2, String str3, String str4, String str5, String str6, String str7, String str8, String str9, String str10, String str11, int i, DefaultConstructorMarker defaultConstructorMarker) {
        this((i & 1) != 0 ? "" : str, (i & 2) != 0 ? "" : str2, (i & 4) != 0 ? "" : str3, (i & 8) != 0 ? "" : str4, (i & 16) != 0 ? "" : str5, (i & 32) != 0 ? "" : str6, (i & 64) != 0 ? "" : str7, (i & WorkQueueKt.BUFFER_CAPACITY) != 0 ? "" : str8, (i & Config.X_DENSITY) != 0 ? "" : str9, (i & 512) != 0 ? "" : str10, (i & 1024) == 0 ? str11 : "");
    }

    public final String getMid() {
        return this.mid;
    }

    public final void setMid(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.mid = str;
    }

    public final String getTid() {
        return this.tid;
    }

    public final void setTid(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.tid = str;
    }

    public final String getBid() {
        return this.bid;
    }

    public final void setBid(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.bid = str;
    }

    public final String getCardNumber() {
        return this.cardNumber;
    }

    public final void setCardNumber(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.cardNumber = str;
    }

    public final String getAmount() {
        return this.amount;
    }

    public final void setAmount(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.amount = str;
    }

    public final String getReffNo() {
        return this.reffNo;
    }

    public final void setReffNo(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.reffNo = str;
    }

    public final String getPrevBalance() {
        return this.prevBalance;
    }

    public final void setPrevBalance(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.prevBalance = str;
    }

    public final String getLastBalance() {
        return this.lastBalance;
    }

    public final void setLastBalance(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.lastBalance = str;
    }

    public final String getSamReport() {
        return this.samReport;
    }

    public final void setSamReport(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.samReport = str;
    }

    public final String getDeviceTimestamp() {
        return this.deviceTimestamp;
    }

    public final void setDeviceTimestamp(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.deviceTimestamp = str;
    }

    public final String getRequestTimestamp() {
        return this.requestTimestamp;
    }

    public final void setRequestTimestamp(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.requestTimestamp = str;
    }
}
