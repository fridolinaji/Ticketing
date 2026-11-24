package id.mdd.mifare_mdd_lib.model;

import com.google.gson.annotations.SerializedName;
import kotlin.Metadata;
import kotlin.jvm.internal.DefaultConstructorMarker;
import kotlin.jvm.internal.Intrinsics;

@Metadata(d1 = {"\u0000\"\n\u0002\u0018\u0002\n\u0002\u0010\u0000\n\u0000\n\u0002\u0010\u000e\n\u0002\b\u0018\n\u0002\u0010\u000b\n\u0002\b\u0002\n\u0002\u0010\b\n\u0002\b\u0002\b\u0086\b\u0018\u00002\u00020\u0001B7\u0012\b\b\u0002\u0010\u0002\u001a\u00020\u0003\u0012\b\b\u0002\u0010\u0004\u001a\u00020\u0003\u0012\b\b\u0002\u0010\u0005\u001a\u00020\u0003\u0012\b\b\u0002\u0010\u0006\u001a\u00020\u0003\u0012\b\b\u0002\u0010\u0007\u001a\u00020\u0003¢\u0006\u0002\u0010\bJ\t\u0010\u0015\u001a\u00020\u0003HÆ\u0003J\t\u0010\u0016\u001a\u00020\u0003HÆ\u0003J\t\u0010\u0017\u001a\u00020\u0003HÆ\u0003J\t\u0010\u0018\u001a\u00020\u0003HÆ\u0003J\t\u0010\u0019\u001a\u00020\u0003HÆ\u0003J;\u0010\u001a\u001a\u00020\u00002\b\b\u0002\u0010\u0002\u001a\u00020\u00032\b\b\u0002\u0010\u0004\u001a\u00020\u00032\b\b\u0002\u0010\u0005\u001a\u00020\u00032\b\b\u0002\u0010\u0006\u001a\u00020\u00032\b\b\u0002\u0010\u0007\u001a\u00020\u0003HÆ\u0001J\u0013\u0010\u001b\u001a\u00020\u001c2\b\u0010\u001d\u001a\u0004\u0018\u00010\u0001HÖ\u0003J\t\u0010\u001e\u001a\u00020\u001fHÖ\u0001J\t\u0010 \u001a\u00020\u0003HÖ\u0001R\u001e\u0010\u0006\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\t\u0010\n\"\u0004\b\u000b\u0010\fR\u001e\u0010\u0004\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\r\u0010\n\"\u0004\b\u000e\u0010\fR\u001e\u0010\u0002\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u000f\u0010\n\"\u0004\b\u0010\u0010\fR\u001e\u0010\u0005\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u0011\u0010\n\"\u0004\b\u0012\u0010\fR\u001e\u0010\u0007\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u0013\u0010\n\"\u0004\b\u0014\u0010\f¨\u0006!"}, d2 = {"Lid/mdd/mifare_mdd_lib/model/DataTopupInquiry;", "", "deductAmount", "", "cardNumber", "prevBalance", "approvalCode", "reffNo", "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)V", "getApprovalCode", "()Ljava/lang/String;", "setApprovalCode", "(Ljava/lang/String;)V", "getCardNumber", "setCardNumber", "getDeductAmount", "setDeductAmount", "getPrevBalance", "setPrevBalance", "getReffNo", "setReffNo", "component1", "component2", "component3", "component4", "component5", "copy", "equals", "", "other", "hashCode", "", "toString", "mifare_mdd_lib_release"}, k = 1, mv = {1, 6, 0}, xi = 48)
public final class DataTopupInquiry {

    @SerializedName("approval_code")
    private String approvalCode;

    @SerializedName("card_number")
    private String cardNumber;

    @SerializedName("topup_amount")
    private String deductAmount;

    @SerializedName("prev_balance")
    private String prevBalance;

    @SerializedName("reff_no")
    private String reffNo;

    public DataTopupInquiry() {
        this(null, null, null, null, null, 31, null);
    }

    public static DataTopupInquiry copy$default(DataTopupInquiry dataTopupInquiry, String str, String str2, String str3, String str4, String str5, int i, Object obj) {
        if ((i & 1) != 0) {
            str = dataTopupInquiry.deductAmount;
        }
        if ((i & 2) != 0) {
            str2 = dataTopupInquiry.cardNumber;
        }
        String str6 = str2;
        if ((i & 4) != 0) {
            str3 = dataTopupInquiry.prevBalance;
        }
        String str7 = str3;
        if ((i & 8) != 0) {
            str4 = dataTopupInquiry.approvalCode;
        }
        String str8 = str4;
        if ((i & 16) != 0) {
            str5 = dataTopupInquiry.reffNo;
        }
        return dataTopupInquiry.copy(str, str6, str7, str8, str5);
    }

    public final String getDeductAmount() {
        return this.deductAmount;
    }

    public final String getCardNumber() {
        return this.cardNumber;
    }

    public final String getPrevBalance() {
        return this.prevBalance;
    }

    public final String getApprovalCode() {
        return this.approvalCode;
    }

    public final String getReffNo() {
        return this.reffNo;
    }

    public final DataTopupInquiry copy(String deductAmount, String cardNumber, String prevBalance, String approvalCode, String reffNo) {
        Intrinsics.checkNotNullParameter(deductAmount, "deductAmount");
        Intrinsics.checkNotNullParameter(cardNumber, "cardNumber");
        Intrinsics.checkNotNullParameter(prevBalance, "prevBalance");
        Intrinsics.checkNotNullParameter(approvalCode, "approvalCode");
        Intrinsics.checkNotNullParameter(reffNo, "reffNo");
        return new DataTopupInquiry(deductAmount, cardNumber, prevBalance, approvalCode, reffNo);
    }

    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof DataTopupInquiry)) {
            return false;
        }
        DataTopupInquiry dataTopupInquiry = (DataTopupInquiry) other;
        return Intrinsics.areEqual(this.deductAmount, dataTopupInquiry.deductAmount) && Intrinsics.areEqual(this.cardNumber, dataTopupInquiry.cardNumber) && Intrinsics.areEqual(this.prevBalance, dataTopupInquiry.prevBalance) && Intrinsics.areEqual(this.approvalCode, dataTopupInquiry.approvalCode) && Intrinsics.areEqual(this.reffNo, dataTopupInquiry.reffNo);
    }

    public int hashCode() {
        return (((((((this.deductAmount.hashCode() * 31) + this.cardNumber.hashCode()) * 31) + this.prevBalance.hashCode()) * 31) + this.approvalCode.hashCode()) * 31) + this.reffNo.hashCode();
    }

    public String toString() {
        return "DataTopupInquiry(deductAmount=" + this.deductAmount + ", cardNumber=" + this.cardNumber + ", prevBalance=" + this.prevBalance + ", approvalCode=" + this.approvalCode + ", reffNo=" + this.reffNo + ')';
    }

    public DataTopupInquiry(String str, String str2, String str3, String str4, String str5) {
        Intrinsics.checkNotNullParameter(str, "deductAmount");
        Intrinsics.checkNotNullParameter(str2, "cardNumber");
        Intrinsics.checkNotNullParameter(str3, "prevBalance");
        Intrinsics.checkNotNullParameter(str4, "approvalCode");
        Intrinsics.checkNotNullParameter(str5, "reffNo");
        this.deductAmount = str;
        this.cardNumber = str2;
        this.prevBalance = str3;
        this.approvalCode = str4;
        this.reffNo = str5;
    }

    public DataTopupInquiry(String str, String str2, String str3, String str4, String str5, int i, DefaultConstructorMarker defaultConstructorMarker) {
        this((i & 1) != 0 ? "0" : str, (i & 2) != 0 ? "0" : str2, (i & 4) != 0 ? "0" : str3, (i & 8) != 0 ? "0" : str4, (i & 16) != 0 ? "0" : str5);
    }

    public final String getDeductAmount() {
        return this.deductAmount;
    }

    public final void setDeductAmount(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.deductAmount = str;
    }

    public final String getCardNumber() {
        return this.cardNumber;
    }

    public final void setCardNumber(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.cardNumber = str;
    }

    public final String getPrevBalance() {
        return this.prevBalance;
    }

    public final void setPrevBalance(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.prevBalance = str;
    }

    public final String getApprovalCode() {
        return this.approvalCode;
    }

    public final void setApprovalCode(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.approvalCode = str;
    }

    public final String getReffNo() {
        return this.reffNo;
    }

    public final void setReffNo(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.reffNo = str;
    }
}
