package id.mdd.mifare_mdd_lib.model;

import com.google.gson.annotations.SerializedName;
import com.sunmi.scan.Config;
import kotlin.Metadata;
import kotlin.jvm.internal.DefaultConstructorMarker;
import kotlin.jvm.internal.Intrinsics;
import kotlinx.coroutines.scheduling.WorkQueueKt;
import org.apache.commons.net.bsd.RCommandClient;

@Metadata(d1 = {"\u0000\"\n\u0002\u0018\u0002\n\u0002\u0010\u0000\n\u0000\n\u0002\u0010\u000e\n\u0002\b,\n\u0002\u0010\u000b\n\u0002\b\u0002\n\u0002\u0010\b\n\u0002\b\u0002\b\u0087\b\u0018\u00002\u00020\u0001Bi\u0012\b\b\u0002\u0010\u0002\u001a\u00020\u0003\u0012\b\b\u0002\u0010\u0004\u001a\u00020\u0003\u0012\b\b\u0002\u0010\u0005\u001a\u00020\u0003\u0012\b\b\u0002\u0010\u0006\u001a\u00020\u0003\u0012\b\b\u0002\u0010\u0007\u001a\u00020\u0003\u0012\b\b\u0002\u0010\b\u001a\u00020\u0003\u0012\b\b\u0002\u0010\t\u001a\u00020\u0003\u0012\b\b\u0002\u0010\n\u001a\u00020\u0003\u0012\b\b\u0002\u0010\u000b\u001a\u00020\u0003\u0012\b\b\u0002\u0010\f\u001a\u00020\u0003¢\u0006\u0002\u0010\rJ\t\u0010$\u001a\u00020\u0003HÆ\u0003J\t\u0010%\u001a\u00020\u0003HÆ\u0003J\t\u0010&\u001a\u00020\u0003HÆ\u0003J\t\u0010'\u001a\u00020\u0003HÆ\u0003J\t\u0010(\u001a\u00020\u0003HÆ\u0003J\t\u0010)\u001a\u00020\u0003HÆ\u0003J\t\u0010*\u001a\u00020\u0003HÆ\u0003J\t\u0010+\u001a\u00020\u0003HÆ\u0003J\t\u0010,\u001a\u00020\u0003HÆ\u0003J\t\u0010-\u001a\u00020\u0003HÆ\u0003Jm\u0010.\u001a\u00020\u00002\b\b\u0002\u0010\u0002\u001a\u00020\u00032\b\b\u0002\u0010\u0004\u001a\u00020\u00032\b\b\u0002\u0010\u0005\u001a\u00020\u00032\b\b\u0002\u0010\u0006\u001a\u00020\u00032\b\b\u0002\u0010\u0007\u001a\u00020\u00032\b\b\u0002\u0010\b\u001a\u00020\u00032\b\b\u0002\u0010\t\u001a\u00020\u00032\b\b\u0002\u0010\n\u001a\u00020\u00032\b\b\u0002\u0010\u000b\u001a\u00020\u00032\b\b\u0002\u0010\f\u001a\u00020\u0003HÆ\u0001J\u0013\u0010/\u001a\u0002002\b\u00101\u001a\u0004\u0018\u00010\u0001HÖ\u0003J\t\u00102\u001a\u000203HÖ\u0001J\t\u00104\u001a\u00020\u0003HÖ\u0001R\u001e\u0010\n\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u000e\u0010\u000f\"\u0004\b\u0010\u0010\u0011R\u001e\u0010\u0002\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u0012\u0010\u000f\"\u0004\b\u0013\u0010\u0011R\u001e\u0010\u0005\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u0014\u0010\u000f\"\u0004\b\u0015\u0010\u0011R\u001e\u0010\u0006\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u0016\u0010\u000f\"\u0004\b\u0017\u0010\u0011R\u001e\u0010\u000b\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u0018\u0010\u000f\"\u0004\b\u0019\u0010\u0011R\u001e\u0010\u0007\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u001a\u0010\u000f\"\u0004\b\u001b\u0010\u0011R\u001e\u0010\t\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u001c\u0010\u000f\"\u0004\b\u001d\u0010\u0011R\u001e\u0010\u0004\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u001e\u0010\u000f\"\u0004\b\u001f\u0010\u0011R\u001e\u0010\f\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b \u0010\u000f\"\u0004\b!\u0010\u0011R\u001e\u0010\b\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\"\u0010\u000f\"\u0004\b#\u0010\u0011¨\u00065"}, d2 = {"Lid/mdd/mifare_mdd_lib/model/TopupConfirmRequest;", "", "cardNumber", "", "samReport", "lastBalance", "paymentMethod", "paymentProvider", "transactionId", "reffNo", "approvalCode", "paymentNotes", "tid", "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)V", "getApprovalCode", "()Ljava/lang/String;", "setApprovalCode", "(Ljava/lang/String;)V", "getCardNumber", "setCardNumber", "getLastBalance", "setLastBalance", "getPaymentMethod", "setPaymentMethod", "getPaymentNotes", "setPaymentNotes", "getPaymentProvider", "setPaymentProvider", "getReffNo", "setReffNo", "getSamReport", "setSamReport", "getTid", "setTid", "getTransactionId", "setTransactionId", "component1", "component10", "component2", "component3", "component4", "component5", "component6", "component7", "component8", "component9", "copy", "equals", "", "other", "hashCode", "", "toString", "mifare_mdd_lib_release"}, k = 1, mv = {1, 6, 0}, xi = 48)
public final class TopupConfirmRequest {

    @SerializedName("approval_code")
    private String approvalCode;

    @SerializedName("card_number")
    private String cardNumber;

    @SerializedName("last_balance")
    private String lastBalance;

    @SerializedName("payment_method")
    private String paymentMethod;

    @SerializedName("payment_notes")
    private String paymentNotes;

    @SerializedName("payment_provider")
    private String paymentProvider;

    @SerializedName("reff_no")
    private String reffNo;

    @SerializedName("sam_report")
    private String samReport;

    @SerializedName("tid")
    private String tid;

    @SerializedName("transaction_id")
    private String transactionId;

    public TopupConfirmRequest() {
        this(null, null, null, null, null, null, null, null, null, null, RCommandClient.MAX_CLIENT_PORT, null);
    }

    public final String getCardNumber() {
        return this.cardNumber;
    }

    public final String getTid() {
        return this.tid;
    }

    public final String getSamReport() {
        return this.samReport;
    }

    public final String getLastBalance() {
        return this.lastBalance;
    }

    public final String getPaymentMethod() {
        return this.paymentMethod;
    }

    public final String getPaymentProvider() {
        return this.paymentProvider;
    }

    public final String getTransactionId() {
        return this.transactionId;
    }

    public final String getReffNo() {
        return this.reffNo;
    }

    public final String getApprovalCode() {
        return this.approvalCode;
    }

    public final String getPaymentNotes() {
        return this.paymentNotes;
    }

    public final TopupConfirmRequest copy(String cardNumber, String samReport, String lastBalance, String paymentMethod, String paymentProvider, String transactionId, String reffNo, String approvalCode, String paymentNotes, String tid) {
        Intrinsics.checkNotNullParameter(cardNumber, "cardNumber");
        Intrinsics.checkNotNullParameter(samReport, "samReport");
        Intrinsics.checkNotNullParameter(lastBalance, "lastBalance");
        Intrinsics.checkNotNullParameter(paymentMethod, "paymentMethod");
        Intrinsics.checkNotNullParameter(paymentProvider, "paymentProvider");
        Intrinsics.checkNotNullParameter(transactionId, "transactionId");
        Intrinsics.checkNotNullParameter(reffNo, "reffNo");
        Intrinsics.checkNotNullParameter(approvalCode, "approvalCode");
        Intrinsics.checkNotNullParameter(paymentNotes, "paymentNotes");
        Intrinsics.checkNotNullParameter(tid, "tid");
        return new TopupConfirmRequest(cardNumber, samReport, lastBalance, paymentMethod, paymentProvider, transactionId, reffNo, approvalCode, paymentNotes, tid);
    }

    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof TopupConfirmRequest)) {
            return false;
        }
        TopupConfirmRequest topupConfirmRequest = (TopupConfirmRequest) other;
        return Intrinsics.areEqual(this.cardNumber, topupConfirmRequest.cardNumber) && Intrinsics.areEqual(this.samReport, topupConfirmRequest.samReport) && Intrinsics.areEqual(this.lastBalance, topupConfirmRequest.lastBalance) && Intrinsics.areEqual(this.paymentMethod, topupConfirmRequest.paymentMethod) && Intrinsics.areEqual(this.paymentProvider, topupConfirmRequest.paymentProvider) && Intrinsics.areEqual(this.transactionId, topupConfirmRequest.transactionId) && Intrinsics.areEqual(this.reffNo, topupConfirmRequest.reffNo) && Intrinsics.areEqual(this.approvalCode, topupConfirmRequest.approvalCode) && Intrinsics.areEqual(this.paymentNotes, topupConfirmRequest.paymentNotes) && Intrinsics.areEqual(this.tid, topupConfirmRequest.tid);
    }

    public int hashCode() {
        return (((((((((((((((((this.cardNumber.hashCode() * 31) + this.samReport.hashCode()) * 31) + this.lastBalance.hashCode()) * 31) + this.paymentMethod.hashCode()) * 31) + this.paymentProvider.hashCode()) * 31) + this.transactionId.hashCode()) * 31) + this.reffNo.hashCode()) * 31) + this.approvalCode.hashCode()) * 31) + this.paymentNotes.hashCode()) * 31) + this.tid.hashCode();
    }

    public String toString() {
        return "TopupConfirmRequest(cardNumber=" + this.cardNumber + ", samReport=" + this.samReport + ", lastBalance=" + this.lastBalance + ", paymentMethod=" + this.paymentMethod + ", paymentProvider=" + this.paymentProvider + ", transactionId=" + this.transactionId + ", reffNo=" + this.reffNo + ", approvalCode=" + this.approvalCode + ", paymentNotes=" + this.paymentNotes + ", tid=" + this.tid + ')';
    }

    public TopupConfirmRequest(String str, String str2, String str3, String str4, String str5, String str6, String str7, String str8, String str9, String str10) {
        Intrinsics.checkNotNullParameter(str, "cardNumber");
        Intrinsics.checkNotNullParameter(str2, "samReport");
        Intrinsics.checkNotNullParameter(str3, "lastBalance");
        Intrinsics.checkNotNullParameter(str4, "paymentMethod");
        Intrinsics.checkNotNullParameter(str5, "paymentProvider");
        Intrinsics.checkNotNullParameter(str6, "transactionId");
        Intrinsics.checkNotNullParameter(str7, "reffNo");
        Intrinsics.checkNotNullParameter(str8, "approvalCode");
        Intrinsics.checkNotNullParameter(str9, "paymentNotes");
        Intrinsics.checkNotNullParameter(str10, "tid");
        this.cardNumber = str;
        this.samReport = str2;
        this.lastBalance = str3;
        this.paymentMethod = str4;
        this.paymentProvider = str5;
        this.transactionId = str6;
        this.reffNo = str7;
        this.approvalCode = str8;
        this.paymentNotes = str9;
        this.tid = str10;
    }

    public TopupConfirmRequest(String str, String str2, String str3, String str4, String str5, String str6, String str7, String str8, String str9, String str10, int i, DefaultConstructorMarker defaultConstructorMarker) {
        this((i & 1) != 0 ? "" : str, (i & 2) != 0 ? "" : str2, (i & 4) != 0 ? "" : str3, (i & 8) != 0 ? "" : str4, (i & 16) != 0 ? "" : str5, (i & 32) != 0 ? "" : str6, (i & 64) != 0 ? "" : str7, (i & WorkQueueKt.BUFFER_CAPACITY) != 0 ? "" : str8, (i & Config.X_DENSITY) != 0 ? "" : str9, (i & 512) == 0 ? str10 : "");
    }

    public final String getCardNumber() {
        return this.cardNumber;
    }

    public final void setCardNumber(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.cardNumber = str;
    }

    public final String getSamReport() {
        return this.samReport;
    }

    public final void setSamReport(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.samReport = str;
    }

    public final String getLastBalance() {
        return this.lastBalance;
    }

    public final void setLastBalance(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.lastBalance = str;
    }

    public final String getPaymentMethod() {
        return this.paymentMethod;
    }

    public final void setPaymentMethod(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.paymentMethod = str;
    }

    public final String getPaymentProvider() {
        return this.paymentProvider;
    }

    public final void setPaymentProvider(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.paymentProvider = str;
    }

    public final String getTransactionId() {
        return this.transactionId;
    }

    public final void setTransactionId(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.transactionId = str;
    }

    public final String getReffNo() {
        return this.reffNo;
    }

    public final void setReffNo(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.reffNo = str;
    }

    public final String getApprovalCode() {
        return this.approvalCode;
    }

    public final void setApprovalCode(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.approvalCode = str;
    }

    public final String getPaymentNotes() {
        return this.paymentNotes;
    }

    public final void setPaymentNotes(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.paymentNotes = str;
    }

    public final String getTid() {
        return this.tid;
    }

    public final void setTid(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.tid = str;
    }
}
