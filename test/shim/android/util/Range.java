package android.util; public class Range<T extends Comparable<? super T>> { T a,b; public Range(T a,T b){this.a=a;this.b=b;} public T getLower(){return a;} public T getUpper(){return b;} }
