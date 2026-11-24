package id.mdd.mifare_mdd_lib.model;

import com.google.gson.annotations.SerializedName;
import com.sunmi.scan.Config;
import kotlin.Metadata;
import kotlin.jvm.internal.DefaultConstructorMarker;
import kotlin.jvm.internal.Intrinsics;
import kotlinx.coroutines.scheduling.WorkQueueKt;

@Metadata(d1 = {"\u0000\"\n\u0002\u0018\u0002\n\u0002\u0010\u0000\n\u0000\n\u0002\u0010\u000e\n\u0002\b\u0003\n\u0002\u0010\u000b\n\u0002\b&\n\u0002\u0010\b\n\u0002\b\u0002\b\u0086\b\u0018\u00002\u00020\u0001Be\u0012\n\b\u0002\u0010\u0002\u001a\u0004\u0018\u00010\u0003\u0012\n\b\u0002\u0010\u0004\u001a\u0004\u0018\u00010\u0003\u0012\n\b\u0002\u0010\u0005\u001a\u0004\u0018\u00010\u0003\u0012\b\b\u0002\u0010\u0006\u001a\u00020\u0007\u0012\b\b\u0002\u0010\b\u001a\u00020\u0007\u0012\b\b\u0002\u0010\t\u001a\u00020\u0007\u0012\b\b\u0002\u0010\n\u001a\u00020\u0003\u0012\b\b\u0002\u0010\u000b\u001a\u00020\u0003\u0012\b\b\u0002\u0010\f\u001a\u00020\u0003¢\u0006\u0002\u0010\rJ\u000b\u0010!\u001a\u0004\u0018\u00010\u0003HÆ\u0003J\u000b\u0010\"\u001a\u0004\u0018\u00010\u0003HÆ\u0003J\u000b\u0010#\u001a\u0004\u0018\u00010\u0003HÆ\u0003J\t\u0010$\u001a\u00020\u0007HÆ\u0003J\t\u0010%\u001a\u00020\u0007HÆ\u0003J\t\u0010&\u001a\u00020\u0007HÆ\u0003J\t\u0010'\u001a\u00020\u0003HÆ\u0003J\t\u0010(\u001a\u00020\u0003HÆ\u0003J\t\u0010)\u001a\u00020\u0003HÆ\u0003Ji\u0010*\u001a\u00020\u00002\n\b\u0002\u0010\u0002\u001a\u0004\u0018\u00010\u00032\n\b\u0002\u0010\u0004\u001a\u0004\u0018\u00010\u00032\n\b\u0002\u0010\u0005\u001a\u0004\u0018\u00010\u00032\b\b\u0002\u0010\u0006\u001a\u00020\u00072\b\b\u0002\u0010\b\u001a\u00020\u00072\b\b\u0002\u0010\t\u001a\u00020\u00072\b\b\u0002\u0010\n\u001a\u00020\u00032\b\b\u0002\u0010\u000b\u001a\u00020\u00032\b\b\u0002\u0010\f\u001a\u00020\u0003HÆ\u0001J\u0013\u0010+\u001a\u00020\u00072\b\u0010,\u001a\u0004\u0018\u00010\u0001HÖ\u0003J\t\u0010-\u001a\u00020.HÖ\u0001J\t\u0010/\u001a\u00020\u0003HÖ\u0001R \u0010\u0002\u001a\u0004\u0018\u00010\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u000e\u0010\u000f\"\u0004\b\u0010\u0010\u0011R\u001e\u0010\u000b\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u0012\u0010\u000f\"\u0004\b\u0013\u0010\u0011R\u001e\u0010\f\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u0014\u0010\u000f\"\u0004\b\u0015\u0010\u0011R \u0010\u0004\u001a\u0004\u0018\u00010\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u0016\u0010\u000f\"\u0004\b\u0017\u0010\u0011R \u0010\u0005\u001a\u0004\u0018\u00010\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u0018\u0010\u000f\"\u0004\b\u0019\u0010\u0011R\u001e\u0010\n\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u001a\u0010\u000f\"\u0004\b\u001b\u0010\u0011R\u001e\u0010\b\u001a\u00020\u00078\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\b\u0010\u001c\"\u0004\b\u001d\u0010\u001eR\u001e\u0010\t\u001a\u00020\u00078\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\t\u0010\u001c\"\u0004\b\u001f\u0010\u001eR\u001e\u0010\u0006\u001a\u00020\u00078\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u0006\u0010\u001c\"\u0004\b \u0010\u001e¨\u00060"}, d2 = {"Lid/mdd/mifare_mdd_lib/model/ValidationCardData;", "", "bin", "", "cardNumber", "cardUid", "isSuspect", "", "isBlock", "isExists", "depositAmount", "cardExpirity", "cardExtendExpirity", "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;ZZZLjava/lang/String;Ljava/lang/String;Ljava/lang/String;)V", "getBin", "()Ljava/lang/String;", "setBin", "(Ljava/lang/String;)V", "getCardExpirity", "setCardExpirity", "getCardExtendExpirity", "setCardExtendExpirity", "getCardNumber", "setCardNumber", "getCardUid", "setCardUid", "getDepositAmount", "setDepositAmount", "()Z", "setBlock", "(Z)V", "setExists", "setSuspect", "component1", "component2", "component3", "component4", "component5", "component6", "component7", "component8", "component9", "copy", "equals", "other", "hashCode", "", "toString", "mifare_mdd_lib_release"}, k = 1, mv = {1, 6, 0}, xi = 48)
public final class ValidationCardData {

    @SerializedName("bin")
    private String bin;

    @SerializedName("card_expirity_epoch")
    private String cardExpirity;

    @SerializedName("card_extend_expirity")
    private String cardExtendExpirity;

    @SerializedName("card_number")
    private String cardNumber;

    @SerializedName("card_uid")
    private String cardUid;

    @SerializedName("card_deposit_amount")
    private String depositAmount;

    @SerializedName("is_block")
    private boolean isBlock;

    @SerializedName("is_exists")
    private boolean isExists;

    @SerializedName("is_suspect")
    private boolean isSuspect;

    public ValidationCardData() {
        this(null, null, null, false, false, false, null, null, null, 511, null);
    }

    public final String getBin() {
        return this.bin;
    }

    public final String getCardNumber() {
        return this.cardNumber;
    }

    public final String getCardUid() {
        return this.cardUid;
    }

    public final boolean getIsSuspect() {
        return this.isSuspect;
    }

    public final boolean getIsBlock() {
        return this.isBlock;
    }

    public final boolean getIsExists() {
        return this.isExists;
    }

    public final String getDepositAmount() {
        return this.depositAmount;
    }

    public final String getCardExpirity() {
        return this.cardExpirity;
    }

    public final String getCardExtendExpirity() {
        return this.cardExtendExpirity;
    }

    public final ValidationCardData copy(String bin, String cardNumber, String cardUid, boolean isSuspect, boolean isBlock, boolean isExists, String depositAmount, String cardExpirity, String cardExtendExpirity) {
        Intrinsics.checkNotNullParameter(depositAmount, "depositAmount");
        Intrinsics.checkNotNullParameter(cardExpirity, "cardExpirity");
        Intrinsics.checkNotNullParameter(cardExtendExpirity, "cardExtendExpirity");
        return new ValidationCardData(bin, cardNumber, cardUid, isSuspect, isBlock, isExists, depositAmount, cardExpirity, cardExtendExpirity);
    }

    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof ValidationCardData)) {
            return false;
        }
        ValidationCardData validationCardData = (ValidationCardData) other;
        return Intrinsics.areEqual(this.bin, validationCardData.bin) && Intrinsics.areEqual(this.cardNumber, validationCardData.cardNumber) && Intrinsics.areEqual(this.cardUid, validationCardData.cardUid) && this.isSuspect == validationCardData.isSuspect && this.isBlock == validationCardData.isBlock && this.isExists == validationCardData.isExists && Intrinsics.areEqual(this.depositAmount, validationCardData.depositAmount) && Intrinsics.areEqual(this.cardExpirity, validationCardData.cardExpirity) && Intrinsics.areEqual(this.cardExtendExpirity, validationCardData.cardExtendExpirity);
    }

    public int hashCode() {
        String str = this.bin;
        int iHashCode = (str == null ? 0 : str.hashCode()) * 31;
        String str2 = this.cardNumber;
        int iHashCode2 = (iHashCode + (str2 == null ? 0 : str2.hashCode())) * 31;
        String str3 = this.cardUid;
        int iHashCode3 = (iHashCode2 + (str3 != null ? str3.hashCode() : 0)) * 31;
        boolean z = this.isSuspect;
        ?? r1 = z;
        if (z) {
            r1 = 1;
        }
        int i = (iHashCode3 + r1) * 31;
        boolean z2 = this.isBlock;
        ?? r2 = z2;
        if (z2) {
            r2 = 1;
        }
        int i2 = (i + r2) * 31;
        boolean z3 = this.isExists;
        return ((((((i2 + (z3 ? 1 : z3)) * 31) + this.depositAmount.hashCode()) * 31) + this.cardExpirity.hashCode()) * 31) + this.cardExtendExpirity.hashCode();
    }

    public String toString() {
        return "ValidationCardData(bin=" + ((Object) this.bin) + ", cardNumber=" + ((Object) this.cardNumber) + ", cardUid=" + ((Object) this.cardUid) + ", isSuspect=" + this.isSuspect + ", isBlock=" + this.isBlock + ", isExists=" + this.isExists + ", depositAmount=" + this.depositAmount + ", cardExpirity=" + this.cardExpirity + ", cardExtendExpirity=" + this.cardExtendExpirity + ')';
    }

    public ValidationCardData(String str, String str2, String str3, boolean z, boolean z2, boolean z3, String str4, String str5, String str6) {
        Intrinsics.checkNotNullParameter(str4, "depositAmount");
        Intrinsics.checkNotNullParameter(str5, "cardExpirity");
        Intrinsics.checkNotNullParameter(str6, "cardExtendExpirity");
        this.bin = str;
        this.cardNumber = str2;
        this.cardUid = str3;
        this.isSuspect = z;
        this.isBlock = z2;
        this.isExists = z3;
        this.depositAmount = str4;
        this.cardExpirity = str5;
        this.cardExtendExpirity = str6;
    }

    public ValidationCardData(String str, String str2, String str3, boolean z, boolean z2, boolean z3, String str4, String str5, String str6, int i, DefaultConstructorMarker defaultConstructorMarker) {
        this((i & 1) != 0 ? null : str, (i & 2) != 0 ? null : str2, (i & 4) == 0 ? str3 : null, (i & 8) != 0 ? false : z, (i & 16) != 0 ? false : z2, (i & 32) == 0 ? z3 : false, (i & 64) != 0 ? "0" : str4, (i & WorkQueueKt.BUFFER_CAPACITY) != 0 ? "0" : str5, (i & Config.X_DENSITY) == 0 ? str6 : "0");
    }

    public final String getBin() {
        return this.bin;
    }

    public final void setBin(String str) {
        this.bin = str;
    }

    public final String getCardNumber() {
        return this.cardNumber;
    }

    public final void setCardNumber(String str) {
        this.cardNumber = str;
    }

    public final String getCardUid() {
        return this.cardUid;
    }

    public final void setCardUid(String str) {
        this.cardUid = str;
    }

    public final boolean isSuspect() {
        return this.isSuspect;
    }

    public final void setSuspect(boolean z) {
        this.isSuspect = z;
    }

    public final boolean isBlock() {
        return this.isBlock;
    }

    public final void setBlock(boolean z) {
        this.isBlock = z;
    }

    public final boolean isExists() {
        return this.isExists;
    }

    public final void setExists(boolean z) {
        this.isExists = z;
    }

    public final String getDepositAmount() {
        return this.depositAmount;
    }

    public final void setDepositAmount(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.depositAmount = str;
    }

    public final String getCardExpirity() {
        return this.cardExpirity;
    }

    public final void setCardExpirity(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.cardExpirity = str;
    }

    public final String getCardExtendExpirity() {
        return this.cardExtendExpirity;
    }

    public final void setCardExtendExpirity(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.cardExtendExpirity = str;
    }
}
