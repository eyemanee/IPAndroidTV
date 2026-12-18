import React from 'react';
import {Composition} from 'remotion';
import {Promo} from './Promo';

export const Root = () => (
  <>
    <Composition id='Promo' component={Promo} durationInFrames={720} fps={30} width={1920} height={1080} />
    <Composition id='PromoVertical' component={Promo} durationInFrames={720} fps={30} width={1080} height={1920} />
  </>
);
