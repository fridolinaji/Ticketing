package id.mdd.mifare_mdd_lib.model;

import com.google.gson.annotations.SerializedName;
import java.util.ArrayList;
import kotlin.Metadata;
import kotlin.jvm.internal.DefaultConstructorMarker;
import kotlin.jvm.internal.Intrinsics;

@Metadata(d1 = {"\u0000:\n\u0002\u0018\u0002\n\u0002\u0010\u0000\n\u0000\n\u0002\u0018\u0002\n\u0000\n\u0002\u0018\u0002\n\u0000\n\u0002\u0018\u0002\n\u0002\u0018\u0002\n\u0002\u0018\u0002\n\u0002\b\u0012\n\u0002\u0010\u000b\n\u0002\b\u0002\n\u0002\u0010\b\n\u0000\n\u0002\u0010\u000e\n\u0000\b\u0086\b\u0018\u00002\u00020\u0001B7\u0012\n\b\u0002\u0010\u0002\u001a\u0004\u0018\u00010\u0003\u0012\n\b\u0002\u0010\u0004\u001a\u0004\u0018\u00010\u0005\u0012\u0018\b\u0002\u0010\u0006\u001a\u0012\u0012\u0004\u0012\u00020\b0\u0007j\b\u0012\u0004\u0012\u00020\b`\t¢\u0006\u0002\u0010\nJ\u000b\u0010\u0017\u001a\u0004\u0018\u00010\u0003HÆ\u0003J\u000b\u0010\u0018\u001a\u0004\u0018\u00010\u0005HÆ\u0003J\u0019\u0010\u0019\u001a\u0012\u0012\u0004\u0012\u00020\b0\u0007j\b\u0012\u0004\u0012\u00020\b`\tHÆ\u0003J;\u0010\u001a\u001a\u00020\u00002\n\b\u0002\u0010\u0002\u001a\u0004\u0018\u00010\u00032\n\b\u0002\u0010\u0004\u001a\u0004\u0018\u00010\u00052\u0018\b\u0002\u0010\u0006\u001a\u0012\u0012\u0004\u0012\u00020\b0\u0007j\b\u0012\u0004\u0012\u00020\b`\tHÆ\u0001J\u0013\u0010\u001b\u001a\u00020\u001c2\b\u0010\u001d\u001a\u0004\u0018\u00010\u0001HÖ\u0003J\t\u0010\u001e\u001a\u00020\u001fHÖ\u0001J\t\u0010 \u001a\u00020!HÖ\u0001R \u0010\u0004\u001a\u0004\u0018\u00010\u00058\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u000b\u0010\f\"\u0004\b\r\u0010\u000eR.\u0010\u0006\u001a\u0012\u0012\u0004\u0012\u00020\b0\u0007j\b\u0012\u0004\u0012\u00020\b`\t8\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u000f\u0010\u0010\"\u0004\b\u0011\u0010\u0012R \u0010\u0002\u001a\u0004\u0018\u00010\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u0013\u0010\u0014\"\u0004\b\u0015\u0010\u0016¨\u0006\""}, d2 = {"Lid/mdd/mifare_mdd_lib/model/DeductPrepaidResponse;", "", "response", "Lid/mdd/mifare_mdd_lib/model/ResponseDeductPrepaid;", "data", "Lid/mdd/mifare_mdd_lib/model/DataDeductPrepaid;", "errors", "Ljava/util/ArrayList;", "Lid/mdd/mifare_mdd_lib/model/ErrorsDeductPrepaid;", "Lkotlin/collections/ArrayList;", "(Lid/mdd/mifare_mdd_lib/model/ResponseDeductPrepaid;Lid/mdd/mifare_mdd_lib/model/DataDeductPrepaid;Ljava/util/ArrayList;)V", "getData", "()Lid/mdd/mifare_mdd_lib/model/DataDeductPrepaid;", "setData", "(Lid/mdd/mifare_mdd_lib/model/DataDeductPrepaid;)V", "getErrors", "()Ljava/util/ArrayList;", "setErrors", "(Ljava/util/ArrayList;)V", "getResponse", "()Lid/mdd/mifare_mdd_lib/model/ResponseDeductPrepaid;", "setResponse", "(Lid/mdd/mifare_mdd_lib/model/ResponseDeductPrepaid;)V", "component1", "component2", "component3", "copy", "equals", "", "other", "hashCode", "", "toString", "", "mifare_mdd_lib_release"}, k = 1, mv = {1, 6, 0}, xi = 48)
public final class DeductPrepaidResponse {

    @SerializedName("data")
    private DataDeductPrepaid data;

    @SerializedName("errors")
    private ArrayList<ErrorsDeductPrepaid> errors;

    @SerializedName("response")
    private ResponseDeductPrepaid response;

    public DeductPrepaidResponse() {
        this(null, null, null, 7, null);
    }

    public static DeductPrepaidResponse copy$default(DeductPrepaidResponse deductPrepaidResponse, ResponseDeductPrepaid responseDeductPrepaid, DataDeductPrepaid dataDeductPrepaid, ArrayList arrayList, int i, Object obj) {
        if ((i & 1) != 0) {
            responseDeductPrepaid = deductPrepaidResponse.response;
        }
        if ((i & 2) != 0) {
            dataDeductPrepaid = deductPrepaidResponse.data;
        }
        if ((i & 4) != 0) {
            arrayList = deductPrepaidResponse.errors;
        }
        return deductPrepaidResponse.copy(responseDeductPrepaid, dataDeductPrepaid, arrayList);
    }

    public final ResponseDeductPrepaid getResponse() {
        return this.response;
    }

    public final DataDeductPrepaid getData() {
        return this.data;
    }

    public final ArrayList<ErrorsDeductPrepaid> component3() {
        return this.errors;
    }

    public final DeductPrepaidResponse copy(ResponseDeductPrepaid response, DataDeductPrepaid data, ArrayList<ErrorsDeductPrepaid> errors) {
        Intrinsics.checkNotNullParameter(errors, "errors");
        return new DeductPrepaidResponse(response, data, errors);
    }

    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof DeductPrepaidResponse)) {
            return false;
        }
        DeductPrepaidResponse deductPrepaidResponse = (DeductPrepaidResponse) other;
        return Intrinsics.areEqual(this.response, deductPrepaidResponse.response) && Intrinsics.areEqual(this.data, deductPrepaidResponse.data) && Intrinsics.areEqual(this.errors, deductPrepaidResponse.errors);
    }

    public int hashCode() {
        ResponseDeductPrepaid responseDeductPrepaid = this.response;
        int iHashCode = (responseDeductPrepaid == null ? 0 : responseDeductPrepaid.hashCode()) * 31;
        DataDeductPrepaid dataDeductPrepaid = this.data;
        return ((iHashCode + (dataDeductPrepaid != null ? dataDeductPrepaid.hashCode() : 0)) * 31) + this.errors.hashCode();
    }

    public String toString() {
        return "DeductPrepaidResponse(response=" + this.response + ", data=" + this.data + ", errors=" + this.errors + ')';
    }

    public DeductPrepaidResponse(ResponseDeductPrepaid responseDeductPrepaid, DataDeductPrepaid dataDeductPrepaid, ArrayList<ErrorsDeductPrepaid> arrayList) {
        Intrinsics.checkNotNullParameter(arrayList, "errors");
        this.response = responseDeductPrepaid;
        this.data = dataDeductPrepaid;
        this.errors = arrayList;
    }

    public DeductPrepaidResponse(ResponseDeductPrepaid responseDeductPrepaid, DataDeductPrepaid dataDeductPrepaid, ArrayList arrayList, int i, DefaultConstructorMarker defaultConstructorMarker) {
        this((i & 1) != 0 ? new ResponseDeductPrepaid(null, null, null, null, 15, null) : responseDeductPrepaid, (i & 2) != 0 ? new DataDeductPrepaid(null, null, null, null, null, 31, null) : dataDeductPrepaid, (i & 4) != 0 ? new ArrayList() : arrayList);
    }

    public final ResponseDeductPrepaid getResponse() {
        return this.response;
    }

    public final void setResponse(ResponseDeductPrepaid responseDeductPrepaid) {
        this.response = responseDeductPrepaid;
    }

    public final DataDeductPrepaid getData() {
        return this.data;
    }

    public final void setData(DataDeductPrepaid dataDeductPrepaid) {
        this.data = dataDeductPrepaid;
    }

    public final ArrayList<ErrorsDeductPrepaid> getErrors() {
        return this.errors;
    }

    public final void setErrors(ArrayList<ErrorsDeductPrepaid> arrayList) {
        Intrinsics.checkNotNullParameter(arrayList, "<set-?>");
        this.errors = arrayList;
    }
}
