package id.mdd.mifare_mdd_lib.model;

import kotlin.Metadata;

@Metadata(d1 = {"\u0000 \n\u0002\u0018\u0002\n\u0002\u0010\u0000\n\u0000\n\u0002\u0010\b\n\u0002\b\f\n\u0002\u0010\u000b\n\u0002\b\u0003\n\u0002\u0010\u000e\n\u0000\b\u0086\b\u0018\u00002\u00020\u0001B\u0015\u0012\u0006\u0010\u0002\u001a\u00020\u0003\u0012\u0006\u0010\u0004\u001a\u00020\u0003¢\u0006\u0002\u0010\u0005J\t\u0010\f\u001a\u00020\u0003HÆ\u0003J\t\u0010\r\u001a\u00020\u0003HÆ\u0003J\u001d\u0010\u000e\u001a\u00020\u00002\b\b\u0002\u0010\u0002\u001a\u00020\u00032\b\b\u0002\u0010\u0004\u001a\u00020\u0003HÆ\u0001J\u0013\u0010\u000f\u001a\u00020\u00102\b\u0010\u0011\u001a\u0004\u0018\u00010\u0001HÖ\u0003J\t\u0010\u0012\u001a\u00020\u0003HÖ\u0001J\t\u0010\u0013\u001a\u00020\u0014HÖ\u0001R\u001a\u0010\u0002\u001a\u00020\u0003X\u0086\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u0006\u0010\u0007\"\u0004\b\b\u0010\tR\u001a\u0010\u0004\u001a\u00020\u0003X\u0086\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\n\u0010\u0007\"\u0004\b\u000b\u0010\t¨\u0006\u0015"}, d2 = {"Lid/mdd/mifare_mdd_lib/model/Gate;", "", "kodeGate", "", "quantity", "(II)V", "getKodeGate", "()I", "setKodeGate", "(I)V", "getQuantity", "setQuantity", "component1", "component2", "copy", "equals", "", "other", "hashCode", "toString", "", "mifare_mdd_lib_release"}, k = 1, mv = {1, 6, 0}, xi = 48)
public final class Gate {
    private int kodeGate;
    private int quantity;

    public static Gate copy$default(Gate gate, int i, int i2, int i3, Object obj) {
        if ((i3 & 1) != 0) {
            i = gate.kodeGate;
        }
        if ((i3 & 2) != 0) {
            i2 = gate.quantity;
        }
        return gate.copy(i, i2);
    }

    public final int getKodeGate() {
        return this.kodeGate;
    }

    public final int getQuantity() {
        return this.quantity;
    }

    public final Gate copy(int kodeGate, int quantity) {
        return new Gate(kodeGate, quantity);
    }

    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof Gate)) {
            return false;
        }
        Gate gate = (Gate) other;
        return this.kodeGate == gate.kodeGate && this.quantity == gate.quantity;
    }

    public int hashCode() {
        return (Integer.hashCode(this.kodeGate) * 31) + Integer.hashCode(this.quantity);
    }

    public String toString() {
        return "Gate(kodeGate=" + this.kodeGate + ", quantity=" + this.quantity + ')';
    }

    public Gate(int i, int i2) {
        this.kodeGate = i;
        this.quantity = i2;
    }

    public final int getKodeGate() {
        return this.kodeGate;
    }

    public final int getQuantity() {
        return this.quantity;
    }

    public final void setKodeGate(int i) {
        this.kodeGate = i;
    }

    public final void setQuantity(int i) {
        this.quantity = i;
    }
}
