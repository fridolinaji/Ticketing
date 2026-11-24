package id.mdd.mifare_mdd_lib.model;

import com.google.gson.annotations.SerializedName;
import kotlin.Metadata;
import kotlin.jvm.internal.DefaultConstructorMarker;
import kotlin.jvm.internal.Intrinsics;

@Metadata(d1 = {"\u0000\"\n\u0002\u0018\u0002\n\u0002\u0010\u0000\n\u0000\n\u0002\u0010\u000e\n\u0002\b\u0010\n\u0002\u0010\u000b\n\u0002\b\u0002\n\u0002\u0010\b\n\u0002\b\u0002\b\u0087\b\u0018\u00002\u00020\u0001B#\u0012\b\b\u0002\u0010\u0002\u001a\u00020\u0003\u0012\b\b\u0002\u0010\u0004\u001a\u00020\u0003\u0012\b\b\u0002\u0010\u0005\u001a\u00020\u0003¢\u0006\u0002\u0010\u0006J\t\u0010\u000f\u001a\u00020\u0003HÆ\u0003J\t\u0010\u0010\u001a\u00020\u0003HÆ\u0003J\t\u0010\u0011\u001a\u00020\u0003HÆ\u0003J'\u0010\u0012\u001a\u00020\u00002\b\b\u0002\u0010\u0002\u001a\u00020\u00032\b\b\u0002\u0010\u0004\u001a\u00020\u00032\b\b\u0002\u0010\u0005\u001a\u00020\u0003HÆ\u0001J\u0013\u0010\u0013\u001a\u00020\u00142\b\u0010\u0015\u001a\u0004\u0018\u00010\u0001HÖ\u0003J\t\u0010\u0016\u001a\u00020\u0017HÖ\u0001J\t\u0010\u0018\u001a\u00020\u0003HÖ\u0001R\u001e\u0010\u0005\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u0007\u0010\b\"\u0004\b\t\u0010\nR\u001e\u0010\u0002\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u000b\u0010\b\"\u0004\b\f\u0010\nR\u001e\u0010\u0004\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\r\u0010\b\"\u0004\b\u000e\u0010\n¨\u0006\u0019"}, d2 = {"Lid/mdd/mifare_mdd_lib/model/ValidationRequest;", "", "cardNumber", "", "cardUid", "bin", "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)V", "getBin", "()Ljava/lang/String;", "setBin", "(Ljava/lang/String;)V", "getCardNumber", "setCardNumber", "getCardUid", "setCardUid", "component1", "component2", "component3", "copy", "equals", "", "other", "hashCode", "", "toString", "mifare_mdd_lib_release"}, k = 1, mv = {1, 6, 0}, xi = 48)
public final class ValidationRequest {

    @SerializedName("bin")
    private String bin;

    @SerializedName("card_number")
    private String cardNumber;

    @SerializedName("card_uid")
    private String cardUid;

    public ValidationRequest() {
        this(null, null, null, 7, null);
    }

    public static ValidationRequest copy$default(ValidationRequest validationRequest, String str, String str2, String str3, int i, Object obj) {
        if ((i & 1) != 0) {
            str = validationRequest.cardNumber;
        }
        if ((i & 2) != 0) {
            str2 = validationRequest.cardUid;
        }
        if ((i & 4) != 0) {
            str3 = validationRequest.bin;
        }
        return validationRequest.copy(str, str2, str3);
    }

    public final String getCardNumber() {
        return this.cardNumber;
    }

    public final String getCardUid() {
        return this.cardUid;
    }

    public final String getBin() {
        return this.bin;
    }

    public final ValidationRequest copy(String cardNumber, String cardUid, String bin) {
        Intrinsics.checkNotNullParameter(cardNumber, "cardNumber");
        Intrinsics.checkNotNullParameter(cardUid, "cardUid");
        Intrinsics.checkNotNullParameter(bin, "bin");
        return new ValidationRequest(cardNumber, cardUid, bin);
    }

    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof ValidationRequest)) {
            return false;
        }
        ValidationRequest validationRequest = (ValidationRequest) other;
        return Intrinsics.areEqual(this.cardNumber, validationRequest.cardNumber) && Intrinsics.areEqual(this.cardUid, validationRequest.cardUid) && Intrinsics.areEqual(this.bin, validationRequest.bin);
    }

    public int hashCode() {
        return (((this.cardNumber.hashCode() * 31) + this.cardUid.hashCode()) * 31) + this.bin.hashCode();
    }

    public String toString() {
        return "ValidationRequest(cardNumber=" + this.cardNumber + ", cardUid=" + this.cardUid + ", bin=" + this.bin + ')';
    }

    public ValidationRequest(String str, String str2, String str3) {
        Intrinsics.checkNotNullParameter(str, "cardNumber");
        Intrinsics.checkNotNullParameter(str2, "cardUid");
        Intrinsics.checkNotNullParameter(str3, "bin");
        this.cardNumber = str;
        this.cardUid = str2;
        this.bin = str3;
    }

    public ValidationRequest(String str, String str2, String str3, int i, DefaultConstructorMarker defaultConstructorMarker) {
        this((i & 1) != 0 ? "" : str, (i & 2) != 0 ? "" : str2, (i & 4) != 0 ? "" : str3);
    }

    public final String getCardNumber() {
        return this.cardNumber;
    }

    public final void setCardNumber(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.cardNumber = str;
    }

    public final String getCardUid() {
        return this.cardUid;
    }

    public final void setCardUid(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.cardUid = str;
    }

    public final String getBin() {
        return this.bin;
    }

    public final void setBin(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.bin = str;
    }
}
