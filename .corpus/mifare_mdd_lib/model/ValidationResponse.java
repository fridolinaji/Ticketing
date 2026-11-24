package id.mdd.mifare_mdd_lib.model;

import com.google.gson.annotations.SerializedName;
import kotlin.Metadata;
import kotlin.jvm.internal.DefaultConstructorMarker;
import kotlin.jvm.internal.Intrinsics;

@Metadata(d1 = {"\u0000,\n\u0002\u0018\u0002\n\u0002\u0010\u0000\n\u0000\n\u0002\u0018\u0002\n\u0000\n\u0002\u0018\u0002\n\u0002\b\r\n\u0002\u0010\u000b\n\u0002\b\u0002\n\u0002\u0010\b\n\u0000\n\u0002\u0010\u000e\n\u0000\b\u0086\b\u0018\u00002\u00020\u0001B\u001d\u0012\n\b\u0002\u0010\u0002\u001a\u0004\u0018\u00010\u0003\u0012\n\b\u0002\u0010\u0004\u001a\u0004\u0018\u00010\u0005¢\u0006\u0002\u0010\u0006J\u000b\u0010\u000f\u001a\u0004\u0018\u00010\u0003HÆ\u0003J\u000b\u0010\u0010\u001a\u0004\u0018\u00010\u0005HÆ\u0003J!\u0010\u0011\u001a\u00020\u00002\n\b\u0002\u0010\u0002\u001a\u0004\u0018\u00010\u00032\n\b\u0002\u0010\u0004\u001a\u0004\u0018\u00010\u0005HÆ\u0001J\u0013\u0010\u0012\u001a\u00020\u00132\b\u0010\u0014\u001a\u0004\u0018\u00010\u0001HÖ\u0003J\t\u0010\u0015\u001a\u00020\u0016HÖ\u0001J\t\u0010\u0017\u001a\u00020\u0018HÖ\u0001R \u0010\u0004\u001a\u0004\u0018\u00010\u00058\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u0007\u0010\b\"\u0004\b\t\u0010\nR \u0010\u0002\u001a\u0004\u0018\u00010\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u000b\u0010\f\"\u0004\b\r\u0010\u000e¨\u0006\u0019"}, d2 = {"Lid/mdd/mifare_mdd_lib/model/ValidationResponse;", "", "validationCardResponse", "Lid/mdd/mifare_mdd_lib/model/ValidationCardResponse;", "validationCardData", "Lid/mdd/mifare_mdd_lib/model/ValidationCardData;", "(Lid/mdd/mifare_mdd_lib/model/ValidationCardResponse;Lid/mdd/mifare_mdd_lib/model/ValidationCardData;)V", "getValidationCardData", "()Lid/mdd/mifare_mdd_lib/model/ValidationCardData;", "setValidationCardData", "(Lid/mdd/mifare_mdd_lib/model/ValidationCardData;)V", "getValidationCardResponse", "()Lid/mdd/mifare_mdd_lib/model/ValidationCardResponse;", "setValidationCardResponse", "(Lid/mdd/mifare_mdd_lib/model/ValidationCardResponse;)V", "component1", "component2", "copy", "equals", "", "other", "hashCode", "", "toString", "", "mifare_mdd_lib_release"}, k = 1, mv = {1, 6, 0}, xi = 48)
public final class ValidationResponse {

    @SerializedName("data")
    private ValidationCardData validationCardData;

    @SerializedName("response")
    private ValidationCardResponse validationCardResponse;

    public ValidationResponse() {
        this(null, 0 == true ? 1 : 0, 3, 0 == true ? 1 : 0);
    }

    public static ValidationResponse copy$default(ValidationResponse validationResponse, ValidationCardResponse validationCardResponse, ValidationCardData validationCardData, int i, Object obj) {
        if ((i & 1) != 0) {
            validationCardResponse = validationResponse.validationCardResponse;
        }
        if ((i & 2) != 0) {
            validationCardData = validationResponse.validationCardData;
        }
        return validationResponse.copy(validationCardResponse, validationCardData);
    }

    public final ValidationCardResponse getValidationCardResponse() {
        return this.validationCardResponse;
    }

    public final ValidationCardData getValidationCardData() {
        return this.validationCardData;
    }

    public final ValidationResponse copy(ValidationCardResponse validationCardResponse, ValidationCardData validationCardData) {
        return new ValidationResponse(validationCardResponse, validationCardData);
    }

    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof ValidationResponse)) {
            return false;
        }
        ValidationResponse validationResponse = (ValidationResponse) other;
        return Intrinsics.areEqual(this.validationCardResponse, validationResponse.validationCardResponse) && Intrinsics.areEqual(this.validationCardData, validationResponse.validationCardData);
    }

    public int hashCode() {
        ValidationCardResponse validationCardResponse = this.validationCardResponse;
        int iHashCode = (validationCardResponse == null ? 0 : validationCardResponse.hashCode()) * 31;
        ValidationCardData validationCardData = this.validationCardData;
        return iHashCode + (validationCardData != null ? validationCardData.hashCode() : 0);
    }

    public String toString() {
        return "ValidationResponse(validationCardResponse=" + this.validationCardResponse + ", validationCardData=" + this.validationCardData + ')';
    }

    public ValidationResponse(ValidationCardResponse validationCardResponse, ValidationCardData validationCardData) {
        this.validationCardResponse = validationCardResponse;
        this.validationCardData = validationCardData;
    }

    public ValidationResponse(ValidationCardResponse validationCardResponse, ValidationCardData validationCardData, int i, DefaultConstructorMarker defaultConstructorMarker) {
        this((i & 1) != 0 ? new ValidationCardResponse(null, null, null, null, null, 31, null) : validationCardResponse, (i & 2) != 0 ? new ValidationCardData(null, null, null, false, false, false, null, null, null, 511, null) : validationCardData);
    }

    public final ValidationCardResponse getValidationCardResponse() {
        return this.validationCardResponse;
    }

    public final void setValidationCardResponse(ValidationCardResponse validationCardResponse) {
        this.validationCardResponse = validationCardResponse;
    }

    public final ValidationCardData getValidationCardData() {
        return this.validationCardData;
    }

    public final void setValidationCardData(ValidationCardData validationCardData) {
        this.validationCardData = validationCardData;
    }
}
