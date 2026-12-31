grammar Overflow;

@parser::members {
    static int fall(int depth) {
        return fall(depth + 1) + 1;
    }
}

start
    : 'x' { fall(0); } EOF
    ;

nest[int levels]
    : { if ($levels > 0) nest($levels - 1); }
    ;
