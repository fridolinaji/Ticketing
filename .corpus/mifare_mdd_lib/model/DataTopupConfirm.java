package id.mdd.mifare_mdd_lib.model;

import com.google.gson.annotations.SerializedName;
import kotlin.Metadata;
import kotlin.jvm.internal.DefaultConstructorMarker;
import kotlin.jvm.internal.Intrinsics;

@Metadata(d1 = {"\u0000\"\n\u0002\u0018\u0002\n\u0002\u0010\u0000\n\u0000\n\u0002\u0010\u000e\n\u0002\b\u001c\n\u0002\u0010\u000b\n\u0002\b\u0002\n\u0002\u0010\b\n\u0002\b\u0002\b\u0086\b\u0018\u00002\u00020\u0001BA\u0012\b\b\u0002\u0010\u0002\u001a\u00020\u0003\u0012\b\b\u0002\u0010\u0004\u001a\u00020\u0003\u0012\b\b\u0002\u0010\u0005\u001a\u00020\u0003\u0012\b\b\u0002\u0010\u0006\u001a\u00020\u0003\u0012\b\b\u0002\u0010\u0007\u001a\u00020\u0003\u0012\b\b\u0002\u0010\b\u001a\u00020\u0003¢\u0006\u0002\u0010\tJ\t\u0010\u0018\u001a\u00020\u0003HÆ\u0003J\t\u0010\u0019\u001a\u00020\u0003HÆ\u0003J\t\u0010\u001a\u001a\u00020\u0003HÆ\u0003J\t\u0010\u001b\u001a\u00020\u0003HÆ\u0003J\t\u0010\u001c\u001a\u00020\u0003HÆ\u0003J\t\u0010\u001d\u001a\u00020\u0003HÆ\u0003JE\u0010\u001e\u001a\u00020\u00002\b\b\u0002\u0010\u0002\u001a\u00020\u00032\b\b\u0002\u0010\u0004\u001a\u00020\u00032\b\b\u0002\u0010\u0005\u001a\u00020\u00032\b\b\u0002\u0010\u0006\u001a\u00020\u00032\b\b\u0002\u0010\u0007\u001a\u00020\u00032\b\b\u0002\u0010\b\u001a\u00020\u0003HÆ\u0001J\u0013\u0010\u001f\u001a\u00020 2\b\u0010!\u001a\u0004\u0018\u00010\u0001HÖ\u0003J\t\u0010\"\u001a\u00020#HÖ\u0001J\t\u0010$\u001a\u00020\u0003HÖ\u0001R\u001e\u0010\u0007\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\n\u0010\u000b\"\u0004\b\f\u0010\rR\u001e\u0010\u0004\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u000e\u0010\u000b\"\u0004\b\u000f\u0010\rR\u001e\u0010\u0002\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u0010\u0010\u000b\"\u0004\b\u0011\u0010\rR\u001e\u0010\u0006\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u0012\u0010\u000b\"\u0004\b\u0013\u0010\rR\u001e\u0010\u0005\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u0014\u0010\u000b\"\u0004\b\u0015\u0010\rR\u001e\u0010\b\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u0016\u0010\u000b\"\u0004\b\u0017\u0010\r¨\u0006%"}, d2 = {"Lid/mdd/mifare_mdd_lib/model/DataTopupConfirm;", "", "deductAmount", "", "cardNumber", "prevBalance", "lastBalance", "approvalCode", "reffNo", "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)V", "getApprovalCode", "()Ljava/lang/String;", "setApprovalCode", "(Ljava/lang/String;)V", "getCardNumber", "setCardNumber", "getDeductAmount", "setDeductAmount", "getLastBalance", "setLastBalance", "getPrevBalance", "setPrevBalance", "getReffNo", "setReffNo", "component1", "component2", "component3", "component4", "component5", "component6", "copy", "equals", "", "other", "hashCode", "", "toString", "mifare_mdd_lib_release"}, k = 1, mv = {1, 6, 0}, xi = 48)
public final class DataTopupConfirm {

    @SerializedName("approval_code")
    private String approvalCode;

    @SerializedName("card_number")
    private String cardNumber;

    @SerializedName("topup_amount")
    private String deductAmount;

    @SerializedName("last_balance")
    private String lastBalance;

    @SerializedName("prev_balance")
    private String prevBalance;

    @SerializedName("reff_no")
    private String reffNo;

    public DataTopupConfirm() {
        this(null, null, null, null, null, null, 63, null);
    }

    public static DataTopupConfirm copy$default(DataTopupConfirm dataTopupConfirm, String str, String str2, String str3, String str4, String str5, String str6, int i, Object obj) {
        if ((i & 1) != 0) {
            str = dataTopupConfirm.deductAmount;
        }
        if ((i & 2) != 0) {
            str2 = dataTopupConfirm.cardNumber;
        }
        String str7 = str2;
        if ((i & 4) != 0) {
            str3 = dataTopupConfirm.prevBalance;
        }
        String str8 = str3;
        if ((i & 8) != 0) {
            str4 = dataTopupConfirm.lastBalance;
        }
        String str9 = str4;
        if ((i & 16) != 0) {
            str5 = dataTopupConfirm.approvalCode;
        }
        String str10 = str5;
        if ((i & 32) != 0) {
            str6 = dataTopupConfirm.reffNo;
        }
        return dataTopupConfirm.copy(str, str7, str8, str9, str10, str6);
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

    public final String getLastBalance() {
        return this.lastBalance;
    }

    public final String getApprovalCode() {
        return this.approvalCode;
    }

    public final String getReffNo() {
        return this.reffNo;
    }

    public final DataTopupConfirm copy(String deductAmount, String cardNumber, String prevBalance, String lastBalance, String approvalCode, String reffNo) {
        Intrinsics.checkNotNullParameter(deductAmount, "deductAmount");
        Intrinsics.checkNotNullParameter(cardNumber, "cardNumber");
        Intrinsics.checkNotNullParameter(prevBalance, "prevBalance");
        Intrinsics.checkNotNullParameter(lastBalance, "lastBalance");
        Intrinsics.checkNotNullParameter(approvalCode, "approvalCode");
        Intrinsics.checkNotNullParameter(reffNo, "reffNo");
        return new DataTopupConfirm(deductAmount, cardNumber, prevBalance, lastBalance, approvalCode, reffNo);
    }

    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof DataTopupConfirm)) {
            return false;
        }
        DataTopupConfirm dataTopupConfirm = (DataTopupConfirm) other;
        return Intrinsics.areEqual(this.deductAmount, dataTopupConfirm.deductAmount) && Intrinsics.areEqual(this.cardNumber, dataTopupConfirm.cardNumber) && Intrinsics.areEqual(this.prevBalance, dataTopupConfirm.prevBalance) && Intrinsics.areEqual(this.lastBalance, dataTopupConfirm.lastBalance) && Intrinsics.areEqual(this.approvalCode, dataTopupConfirm.approvalCode) && Intrinsics.areEqual(this.reffNo, dataTopupConfirm.reffNo);
    }

    public int hashCode() {
        return (((((((((this.deductAmount.hashCode() * 31) + this.cardNumber.hashCode()) * 31) + this.prevBalance.hashCode()) * 31) + this.lastBalance.hashCode()) * 31) + this.approvalCode.hashCode()) * 31) + this.reffNo.hashCode();
    }

    public String toString() {
        return "DataTopupConfirm(deductAmount=" + this.deductAmount + ", cardNumber=" + this.cardNumber + ", prevBalance=" + this.prevBalance + ", lastBalance=" + this.lastBalance + ", approvalCode=" + this.approvalCode + ", reffNo=" + this.reffNo + ')';
    }

    public DataTopupConfirm(String str, String str2, String str3, String str4, String str5, String str6) {
        Intrinsics.checkNotNullParameter(str, "deductAmount");
        Intrinsics.checkNotNullParameter(str2, "cardNumber");
        Intrinsics.checkNotNullParameter(str3, "prevBalance");
        Intrinsics.checkNotNullParameter(str4, "lastBalance");
        Intrinsics.checkNotNullParameter(str5, "approvalCode");
        Intrinsics.checkNotNullParameter(str6, "reffNo");
        this.deductAmount = str;
        this.cardNumber = str2;
        this.prevBalance = str3;
        this.lastBalance = str4;
        this.approvalCode = str5;
        this.reffNo = str6;
    }

    public DataTopupConfirm(String str, String str2, String str3, String str4, String str5, String str6, int i, DefaultConstructorMarker defaultConstructorMarker) {
        this((i & 1) != 0 ? "0" : str, (i & 2) != 0 ? "0" : str2, (i & 4) != 0 ? "0" : str3, (i & 8) != 0 ? "0" : str4, (i & 16) != 0 ? "0" : str5, (i & 32) != 0 ? "0" : str6);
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

    public final String getLastBalance() {
        return this.lastBalance;
    }

    public final void setLastBalance(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.lastBalance = str;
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
