package id.mdd.mifare_mdd_lib.model;

import com.google.gson.annotations.SerializedName;
import com.sunmi.scan.Config;
import kotlin.Metadata;
import kotlin.jvm.internal.DefaultConstructorMarker;
import kotlin.jvm.internal.Intrinsics;
import kotlinx.coroutines.scheduling.WorkQueueKt;

@Metadata(d1 = {"\u0000\"\n\u0002\u0018\u0002\n\u0002\u0010\u0000\n\u0000\n\u0002\u0010\u000e\n\u0002\b0\n\u0002\u0010\u000b\n\u0002\b\u0002\n\u0002\u0010\b\n\u0002\b\u0002\b\u0087\b\u0018\u00002\u00020\u0001Bs\u0012\b\b\u0002\u0010\u0002\u001a\u00020\u0003\u0012\b\b\u0002\u0010\u0004\u001a\u00020\u0003\u0012\b\b\u0002\u0010\u0005\u001a\u00020\u0003\u0012\b\b\u0002\u0010\u0006\u001a\u00020\u0003\u0012\b\b\u0002\u0010\u0007\u001a\u00020\u0003\u0012\b\b\u0002\u0010\b\u001a\u00020\u0003\u0012\b\b\u0002\u0010\t\u001a\u00020\u0003\u0012\b\b\u0002\u0010\n\u001a\u00020\u0003\u0012\b\b\u0002\u0010\u000b\u001a\u00020\u0003\u0012\b\b\u0002\u0010\f\u001a\u00020\u0003\u0012\b\b\u0002\u0010\r\u001a\u00020\u0003¢\u0006\u0002\u0010\u000eJ\t\u0010'\u001a\u00020\u0003HÆ\u0003J\t\u0010(\u001a\u00020\u0003HÆ\u0003J\t\u0010)\u001a\u00020\u0003HÆ\u0003J\t\u0010*\u001a\u00020\u0003HÆ\u0003J\t\u0010+\u001a\u00020\u0003HÆ\u0003J\t\u0010,\u001a\u00020\u0003HÆ\u0003J\t\u0010-\u001a\u00020\u0003HÆ\u0003J\t\u0010.\u001a\u00020\u0003HÆ\u0003J\t\u0010/\u001a\u00020\u0003HÆ\u0003J\t\u00100\u001a\u00020\u0003HÆ\u0003J\t\u00101\u001a\u00020\u0003HÆ\u0003Jw\u00102\u001a\u00020\u00002\b\b\u0002\u0010\u0002\u001a\u00020\u00032\b\b\u0002\u0010\u0004\u001a\u00020\u00032\b\b\u0002\u0010\u0005\u001a\u00020\u00032\b\b\u0002\u0010\u0006\u001a\u00020\u00032\b\b\u0002\u0010\u0007\u001a\u00020\u00032\b\b\u0002\u0010\b\u001a\u00020\u00032\b\b\u0002\u0010\t\u001a\u00020\u00032\b\b\u0002\u0010\n\u001a\u00020\u00032\b\b\u0002\u0010\u000b\u001a\u00020\u00032\b\b\u0002\u0010\f\u001a\u00020\u00032\b\b\u0002\u0010\r\u001a\u00020\u0003HÆ\u0001J\u0013\u00103\u001a\u0002042\b\u00105\u001a\u0004\u0018\u00010\u0001HÖ\u0003J\t\u00106\u001a\u000207HÖ\u0001J\t\u00108\u001a\u00020\u0003HÖ\u0001R\u001e\u0010\u0006\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u000f\u0010\u0010\"\u0004\b\u0011\u0010\u0012R\u001e\u0010\u0004\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u0013\u0010\u0010\"\u0004\b\u0014\u0010\u0012R\u001e\u0010\u0005\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u0015\u0010\u0010\"\u0004\b\u0016\u0010\u0012R\u001e\u0010\t\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u0017\u0010\u0010\"\u0004\b\u0018\u0010\u0012R\u001e\u0010\f\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u0019\u0010\u0010\"\u0004\b\u001a\u0010\u0012R\u001e\u0010\r\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u001b\u0010\u0010\"\u0004\b\u001c\u0010\u0012R\u001e\u0010\b\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u001d\u0010\u0010\"\u0004\b\u001e\u0010\u0012R\u001e\u0010\u0007\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u001f\u0010\u0010\"\u0004\b \u0010\u0012R\u001e\u0010\n\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b!\u0010\u0010\"\u0004\b\"\u0010\u0012R\u001e\u0010\u0002\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b#\u0010\u0010\"\u0004\b$\u0010\u0012R\u001e\u0010\u000b\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b%\u0010\u0010\"\u0004\b&\u0010\u0012¨\u00069"}, d2 = {"Lid/mdd/mifare_mdd_lib/model/TopupInquiryRequest;", "", "tid", "", "bid", "cardNumber", "amount", "reffNo", "prevBalance", "deviceTimestamp", "requestTimestamp", "username", "outletId", "persoReff", "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)V", "getAmount", "()Ljava/lang/String;", "setAmount", "(Ljava/lang/String;)V", "getBid", "setBid", "getCardNumber", "setCardNumber", "getDeviceTimestamp", "setDeviceTimestamp", "getOutletId", "setOutletId", "getPersoReff", "setPersoReff", "getPrevBalance", "setPrevBalance", "getReffNo", "setReffNo", "getRequestTimestamp", "setRequestTimestamp", "getTid", "setTid", "getUsername", "setUsername", "component1", "component10", "component11", "component2", "component3", "component4", "component5", "component6", "component7", "component8", "component9", "copy", "equals", "", "other", "hashCode", "", "toString", "mifare_mdd_lib_release"}, k = 1, mv = {1, 6, 0}, xi = 48)
public final class TopupInquiryRequest {

    @SerializedName("amount")
    private String amount;

    @SerializedName("bid")
    private String bid;

    @SerializedName("card_number")
    private String cardNumber;

    @SerializedName("device_timestamp")
    private String deviceTimestamp;

    @SerializedName("outlet_id")
    private String outletId;

    @SerializedName("perso_reff")
    private String persoReff;

    @SerializedName("prev_balance")
    private String prevBalance;

    @SerializedName("reff_no")
    private String reffNo;

    @SerializedName("request_timestamp")
    private String requestTimestamp;

    @SerializedName("tid")
    private String tid;

    @SerializedName("username")
    private String username;

    public TopupInquiryRequest() {
        this(null, null, null, null, null, null, null, null, null, null, null, 2047, null);
    }

    public final String getTid() {
        return this.tid;
    }

    public final String getOutletId() {
        return this.outletId;
    }

    public final String getPersoReff() {
        return this.persoReff;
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

    public final String getDeviceTimestamp() {
        return this.deviceTimestamp;
    }

    public final String getRequestTimestamp() {
        return this.requestTimestamp;
    }

    public final String getUsername() {
        return this.username;
    }

    public final TopupInquiryRequest copy(String tid, String bid, String cardNumber, String amount, String reffNo, String prevBalance, String deviceTimestamp, String requestTimestamp, String username, String outletId, String persoReff) {
        Intrinsics.checkNotNullParameter(tid, "tid");
        Intrinsics.checkNotNullParameter(bid, "bid");
        Intrinsics.checkNotNullParameter(cardNumber, "cardNumber");
        Intrinsics.checkNotNullParameter(amount, "amount");
        Intrinsics.checkNotNullParameter(reffNo, "reffNo");
        Intrinsics.checkNotNullParameter(prevBalance, "prevBalance");
        Intrinsics.checkNotNullParameter(deviceTimestamp, "deviceTimestamp");
        Intrinsics.checkNotNullParameter(requestTimestamp, "requestTimestamp");
        Intrinsics.checkNotNullParameter(username, "username");
        Intrinsics.checkNotNullParameter(outletId, "outletId");
        Intrinsics.checkNotNullParameter(persoReff, "persoReff");
        return new TopupInquiryRequest(tid, bid, cardNumber, amount, reffNo, prevBalance, deviceTimestamp, requestTimestamp, username, outletId, persoReff);
    }

    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof TopupInquiryRequest)) {
            return false;
        }
        TopupInquiryRequest topupInquiryRequest = (TopupInquiryRequest) other;
        return Intrinsics.areEqual(this.tid, topupInquiryRequest.tid) && Intrinsics.areEqual(this.bid, topupInquiryRequest.bid) && Intrinsics.areEqual(this.cardNumber, topupInquiryRequest.cardNumber) && Intrinsics.areEqual(this.amount, topupInquiryRequest.amount) && Intrinsics.areEqual(this.reffNo, topupInquiryRequest.reffNo) && Intrinsics.areEqual(this.prevBalance, topupInquiryRequest.prevBalance) && Intrinsics.areEqual(this.deviceTimestamp, topupInquiryRequest.deviceTimestamp) && Intrinsics.areEqual(this.requestTimestamp, topupInquiryRequest.requestTimestamp) && Intrinsics.areEqual(this.username, topupInquiryRequest.username) && Intrinsics.areEqual(this.outletId, topupInquiryRequest.outletId) && Intrinsics.areEqual(this.persoReff, topupInquiryRequest.persoReff);
    }

    public int hashCode() {
        return (((((((((((((((((((this.tid.hashCode() * 31) + this.bid.hashCode()) * 31) + this.cardNumber.hashCode()) * 31) + this.amount.hashCode()) * 31) + this.reffNo.hashCode()) * 31) + this.prevBalance.hashCode()) * 31) + this.deviceTimestamp.hashCode()) * 31) + this.requestTimestamp.hashCode()) * 31) + this.username.hashCode()) * 31) + this.outletId.hashCode()) * 31) + this.persoReff.hashCode();
    }

    public String toString() {
        StringBuilder sb = new StringBuilder("TopupInquiryRequest(tid=");
        sb.append(this.tid).append(", bid=").append(this.bid).append(", cardNumber=").append(this.cardNumber).append(", amount=").append(this.amount).append(", reffNo=").append(this.reffNo).append(", prevBalance=").append(this.prevBalance).append(", deviceTimestamp=").append(this.deviceTimestamp).append(", requestTimestamp=").append(this.requestTimestamp).append(", username=").append(this.username).append(", outletId=").append(this.outletId).append(", persoReff=").append(this.persoReff).append(')');
        return sb.toString();
    }

    public TopupInquiryRequest(String str, String str2, String str3, String str4, String str5, String str6, String str7, String str8, String str9, String str10, String str11) {
        Intrinsics.checkNotNullParameter(str, "tid");
        Intrinsics.checkNotNullParameter(str2, "bid");
        Intrinsics.checkNotNullParameter(str3, "cardNumber");
        Intrinsics.checkNotNullParameter(str4, "amount");
        Intrinsics.checkNotNullParameter(str5, "reffNo");
        Intrinsics.checkNotNullParameter(str6, "prevBalance");
        Intrinsics.checkNotNullParameter(str7, "deviceTimestamp");
        Intrinsics.checkNotNullParameter(str8, "requestTimestamp");
        Intrinsics.checkNotNullParameter(str9, "username");
        Intrinsics.checkNotNullParameter(str10, "outletId");
        Intrinsics.checkNotNullParameter(str11, "persoReff");
        this.tid = str;
        this.bid = str2;
        this.cardNumber = str3;
        this.amount = str4;
        this.reffNo = str5;
        this.prevBalance = str6;
        this.deviceTimestamp = str7;
        this.requestTimestamp = str8;
        this.username = str9;
        this.outletId = str10;
        this.persoReff = str11;
    }

    public TopupInquiryRequest(String str, String str2, String str3, String str4, String str5, String str6, String str7, String str8, String str9, String str10, String str11, int i, DefaultConstructorMarker defaultConstructorMarker) {
        this((i & 1) != 0 ? "" : str, (i & 2) != 0 ? "" : str2, (i & 4) != 0 ? "" : str3, (i & 8) != 0 ? "" : str4, (i & 16) != 0 ? "" : str5, (i & 32) != 0 ? "" : str6, (i & 64) != 0 ? "" : str7, (i & WorkQueueKt.BUFFER_CAPACITY) != 0 ? "" : str8, (i & Config.X_DENSITY) != 0 ? "" : str9, (i & 512) != 0 ? "" : str10, (i & 1024) == 0 ? str11 : "");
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

    public final String getUsername() {
        return this.username;
    }

    public final void setUsername(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.username = str;
    }

    public final String getOutletId() {
        return this.outletId;
    }

    public final void setOutletId(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.outletId = str;
    }

    public final String getPersoReff() {
        return this.persoReff;
    }

    public final void setPersoReff(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.persoReff = str;
    }
}
