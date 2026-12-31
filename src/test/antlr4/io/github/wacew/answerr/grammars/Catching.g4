grammar Catching;

inPlain
    : plain EOF
    ;

inRecovering
    : recovering EOF
    ;

inRethrowing
    : rethrowing EOF
    ;

inBroad
    : broad EOF
    ;

plain
    : 'a' ('c' 'd' | 'c' 'f' | '(' plain ')') ('f' |)
    ;

recovering
    : 'a' ('c' 'd' | 'c' 'f' | '(' recovering ')') ('f' |)
    ;
    catch [RecognitionException e] { _errHandler.recover(this, e); }

rethrowing
    : 'a' ('c' 'd' | 'c' 'f' | '(' rethrowing ')') ('f' |)
    ;
    catch [RecognitionException e] { throw e; }

broad
    : 'a' ('c' 'd' | 'c' 'f' | '(' broad ')') ('f' |)
    ;
    catch [Throwable e] { }

guarded
    : 'a' { false }?
    ;
    catch [RecognitionException e] { throw e; }

WS
    : ' '+ -> skip
    ;
